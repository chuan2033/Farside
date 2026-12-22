package hook.HyperBackscreen.hook.target

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes as Asm

/**
 * 宿主 APK 的 dex 内容。按与 [TargetResolver] 相同的判据语义查找类和方法，
 * 让 [ClassTarget] 与 [MethodTarget] 能在电脑上对真实宿主逐条验证。
 */
internal class HostDex(apk: File) {
    private val classes: Map<String, ClassDef> =
        DexFileFactory.loadDexContainer(apk, Opcodes.getDefault()).let { container ->
            container.dexEntryNames
                .flatMap { container.getEntry(it)!!.dexFile.classes }
                .associateBy { javaName(it.type) }
        }

    private val classStrings: Map<String, Set<String>> by lazy {
        classes.mapValues { (_, type) -> type.methods.flatMapTo(mutableSetOf(), ::strings) }
    }

    private val loader = StubLoader()

    operator fun contains(className: String): Boolean = className in classes

    /** 符合 [target] 全部判据（字符串、包范围、形状）的类。 */
    fun find(target: ClassTarget): List<Class<*>> = classStrings
        .filter { (name, used) ->
            (target.packages.isEmpty() || target.packages.any { name.startsWith("$it.") })
                && target.strings.all { wanted ->
                    if (target.exactStrings) wanted in used else used.any { wanted in it }
                }
        }
        .map { load(it.key) }
        .filter { target.shape?.invoke(it) != false }

    /** 符合 [target] 全部判据的方法名。 */
    fun find(target: MethodTarget): List<String> = methods(target.ownerClass)
        .filter { method ->
            val references = references(method)
            val fields = references.filterIsInstance<FieldReference>()
            val calls = references.filterIsInstance<MethodReference>()
            (target.returnType == null || javaName(method.returnType) == target.returnType)
                && method.parameterTypes.map { javaName(it.toString()) } == target.parameterTypes
                && strings(method).containsAll(target.bodyStrings)
                && target.usingFieldDescriptors.all { wanted ->
                    fields.any { "${it.definingClass}->${it.name}:${it.type}" == wanted }
                }
                && target.usingFieldTypes.all { anchor ->
                    fields.any {
                        javaName(it.definingClass) == anchor.declaredClass && javaName(it.type) == anchor.typeName
                    }
                }
                && numbers(method).containsAll(target.usingNumbers.map { it.toLong() })
                && target.invokeMethodSpecs.all { spec -> calls.any { matches(spec, it) } }
        }
        .map { it.name }

    /** [owner] 里用到字符串常量 [string]（整个常量相等）的方法，写成「返回类型(参数类型)」。 */
    fun signaturesUsing(owner: String, string: String): List<String> = methods(owner)
        .filter { string in strings(it) }
        .map { method ->
            javaName(method.returnType) + method.parameterTypes.joinToString(",", "(", ")") { javaName(it.toString()) }
        }

    /** 与宿主类成员签名一致、没有方法体的类，供按反射定位成员的代码使用。 */
    fun load(className: String): Class<*> = Class.forName(className, false, loader)

    private fun methods(owner: String): List<Method> =
        classes[owner]?.methods?.filterNot { it.name.startsWith("<") } ?: emptyList()

    private fun instructions(method: Method): Iterable<Instruction> =
        method.implementation?.instructions ?: emptyList()

    private fun references(method: Method) =
        instructions(method).filterIsInstance<ReferenceInstruction>().map { it.reference }

    private fun strings(method: Method): Set<String> =
        references(method).filterIsInstance<StringReference>().mapTo(mutableSetOf()) { it.string }

    private fun numbers(method: Method): Set<Long> =
        instructions(method).filterIsInstance<WideLiteralInstruction>().mapTo(mutableSetOf()) { it.wideLiteral }

    private fun matches(spec: InvokeMethodSpec, call: MethodReference): Boolean =
        (spec.declaringClass == null || javaName(call.definingClass) == spec.declaringClass)
            && (spec.returnType == null || javaName(call.returnType) == spec.returnType)
            && (spec.parameterTypes == null
                || call.parameterTypes.map { javaName(it.toString()) } == spec.parameterTypes)

    /** 宿主自带的类由 dex 签名生成；系统类用单测环境里的；两边都没有的（ROM 私有类）生成空类。 */
    private inner class StubLoader : ClassLoader(HostDex::class.java.classLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
            findLoadedClass(name)
                ?: (if (name in classes && !name.startsWith("java.")) define(name) else fromParent(name) ?: define(name))
        }

        private fun fromParent(name: String): Class<*>? = runCatching { parent.loadClass(name) }.getOrNull()

        private fun known(type: String): Boolean = javaName(type).let { it in classes || fromParent(it) != null }

        private fun define(name: String): Class<*> {
            val source = classes[name]
            val flags = source?.accessFlags ?: Asm.ACC_PUBLIC
            val isInterface = flags and Asm.ACC_INTERFACE != 0
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(
                Asm.V17,
                (flags and CLASS_FLAGS) or (if (isInterface) Asm.ACC_ABSTRACT else Asm.ACC_SUPER),
                name.replace('.', '/'),
                null,
                source?.superclass?.takeIf(::known)?.let(::internalName) ?: "java/lang/Object",
                source?.interfaces.orEmpty().filter(::known).map(::internalName).toTypedArray(),
            )
            source?.fields?.forEach { writer.visitField(it.accessFlags and 0xFFFF, it.name, it.type, null, null) }
            source?.methods?.filterNot { it.name == "<clinit>" }?.forEach { method ->
                val descriptor = method.parameterTypes.joinToString("", "(", ")") + method.returnType
                val access = method.accessFlags and 0xFFFF and (Asm.ACC_FINAL or Asm.ACC_NATIVE).inv()
                writer.visitMethod(access, method.name, descriptor, null, null).apply {
                    if (access and Asm.ACC_ABSTRACT == 0) {
                        visitCode()
                        visitInsn(Asm.ACONST_NULL)
                        visitInsn(Asm.ATHROW)
                        visitMaxs(0, 0)
                    }
                    visitEnd()
                }
            }
            writer.visitEnd()
            val bytes = writer.toByteArray()
            return defineClass(name, bytes, 0, bytes.size)
        }
    }

    private companion object {
        const val CLASS_FLAGS = Asm.ACC_PUBLIC or Asm.ACC_FINAL or Asm.ACC_INTERFACE or Asm.ACC_ABSTRACT or
            Asm.ACC_SYNTHETIC or Asm.ACC_ENUM

        fun internalName(type: String) = type.substring(1, type.length - 1)

        /** dex 类型描述符换成 Java 源码里的写法，与各定位规格一致。 */
        fun javaName(type: String): String = org.objectweb.asm.Type.getType(type).className
    }
}
