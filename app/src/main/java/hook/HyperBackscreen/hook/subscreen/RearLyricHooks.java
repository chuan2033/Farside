package hook.HyperBackscreen.hook.subscreen;

import static hook.HyperBackscreen.hook.util.HookReflection.findClass;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredConstructor;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.MediaMetadata;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;

import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.hook.ModuleMain;
import hook.HyperBackscreen.lyric.NativeLyricTemplate;
import hook.HyperBackscreen.lyric.RearLyricHost;
import hook.HyperBackscreen.rearmusic.RearMusicCardHost;

/**
 * 背屏实时歌词在背屏中心里的 Hook 点，全部是 MAML 稳定名（{@code com.miui.maml.*} 未混淆）：
 *
 * <ul>
 *   <li>{@code MusicControlScreenElement.<init>(Element, ScreenElementRoot)} 之后：登记卡片。
 *       卡片 XML 里有 {@code name="album_artist_text"} 的 Text 才算背屏自带的音乐卡片，只有它的歌名行 / 歌手行会被替换；</li>
 *   <li>{@code ScreenElement.show(boolean)}、{@code MusicControlScreenElement.pause()/resume()}、
 *       {@code onMusicStateChange(boolean)} 之后：重新判断要不要显示歌词；</li>
 *   <li>{@code updateAlbum(String, String, String)} 前后：播放器车载 / 蓝牙歌词把标题换成歌词时换回真实歌名；
 *       记下原歌手名；歌词显示期间宿主刷新元数据后写回歌词；</li>
 *   <li>{@code finish()}：注销卡片；</li>
 *   <li>{@code MamlView.sendCommand(String)} 之前：歌手行正显示歌词时推迟 {@code enterAod}，先写回歌手名
 *       （AOD 动画按歌手行文字宽度定位），见 {@link RearLyricHost#beforeMamlCommand}。</li>
 * </ul>
 * 背屏桌面前后台与息屏状态由 {@link SubScreenCenterHooks} 已有的 Hook 转发给 {@link RearLyricHost}
 * （同一个方法不能挂两次）。开关关着时这些 Hook 只做登记，不写任何变量。
 */
public final class RearLyricHooks {
    private static final String MUSIC_CONTROL = "com.miui.maml.elements.MusicControlScreenElement";
    private static final String SCREEN_ELEMENT = "com.miui.maml.elements.ScreenElement";
    private static final String SCREEN_ELEMENT_ROOT = "com.miui.maml.ScreenElementRoot";
    private static final String MAML_VIEW = "com.miui.maml.component.MamlView";
    private static final String RESOURCE_MANAGER = "com.miui.maml.ResourceManager";
    private static final String TEXT_ELEMENT = "com.miui.maml.elements.TextScreenElement";
    /** 背屏自带音乐卡片里歌手行 Text 的名字（smart_assistant/music/manifest.xml）。 */
    private static final String STOCK_ARTIST_TEXT = "album_artist_text";

    private final ModuleMain module;

    public RearLyricHooks(@NonNull ModuleMain module) {
        this.module = module;
    }

    public void install(@NonNull ClassLoader classLoader) {
        try {
            installHooks(classLoader);
        } catch (Throwable error) {
            module.log(Log.WARN, Constants.LOG_TAG, "Rear lyric hooks failed", error);
        }
    }

    private void installHooks(@NonNull ClassLoader classLoader) {
        Class<?> music = findClass(MUSIC_CONTROL, classLoader);
        Class<?> root = findClass(SCREEN_ELEMENT_ROOT, classLoader);
        Class<?> screenElement = findClass(SCREEN_ELEMENT, classLoader);
        Constructor<?> constructor = music == null || root == null
                ? null
                : findDeclaredConstructor(music, Element.class, root);
        if (music == null || screenElement == null || constructor == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Rear lyric skipped: MusicControlScreenElement not found");
            return;
        }
        RearLyricHost.install(module);

        boolean created = module.hookConstructorIfPresent(constructor, MUSIC_CONTROL + "#<init>", chain -> {
            Object result = chain.proceed();
            Object dom = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
            RearLyricHost.onCardCreated(chain.getThisObject(), isStockCard(dom), hasNativeLyricPage(dom));
            return result;
        });
        if (!created) return;
        installNativeLyricHooks(classLoader, music);

        module.hookMethodIfPresent(findDeclaredMethod(screenElement, "show", boolean.class),
                SCREEN_ELEMENT + "#show", chain -> {
                    Object result = chain.proceed();
                    Object element = chain.getThisObject();
                    if (music.isInstance(element)) RearLyricHost.onCardChanged(element);
                    return result;
                });
        for (String name : new String[]{"pause", "resume"}) {
            module.hookMethodIfPresent(findDeclaredMethod(music, name), MUSIC_CONTROL + "#" + name, chain -> {
                Object result = chain.proceed();
                RearLyricHost.onCardChanged(chain.getThisObject());
                return result;
            });
        }
        module.hookMethodIfPresent(findDeclaredMethod(music, "onMusicStateChange", boolean.class),
                MUSIC_CONTROL + "#onMusicStateChange", chain -> {
                    Object result = chain.proceed();
                    RearLyricHost.onCardChanged(chain.getThisObject());
                    return result;
                });
        module.hookMethodIfPresent(
                findDeclaredMethod(music, "updateAlbum", String.class, String.class, String.class),
                MUSIC_CONTROL + "#updateAlbum", chain -> {
                    Object element = chain.getThisObject();
                    List<Object> args = chain.getArgs();
                    Object[] rewritten = args.size() == 3
                            ? RearLyricHost.rewriteAlbum(element, args.get(0), args.get(1), args.get(2))
                            : null;
                    Object title = rewritten != null ? rewritten[0] : (args.isEmpty() ? null : args.get(0));
                    Object artist = rewritten != null ? rewritten[1] : (args.size() > 1 ? args.get(1) : null);
                    RearLyricHost.beforeUpdateAlbum(element, title, artist);
                    Object result = rewritten != null ? chain.proceed(rewritten) : chain.proceed();
                    RearLyricHost.afterUpdateAlbum(element);
                    return result;
                });
        module.hookMethodIfPresent(findDeclaredMethod(music, "finish"), MUSIC_CONTROL + "#finish", chain -> {
            RearLyricHost.onCardFinished(chain.getThisObject());
            return chain.proceed();
        });
        installAodCommandHook(classLoader);
        module.log(Log.INFO, Constants.LOG_TAG, "Rear lyric hooks installed");
        installMusicCardHooks(classLoader, music, root);
    }

    /**
     * Farside 音乐卡片的挂载点，全部是 MAML 稳定名：
     * <ul>
     *   <li>{@code MamlView.initMamlview(Context, ScreenElementRoot)} 之后：根节点里有背屏自带音乐卡片时挂上新卡片；</li>
     *   <li>{@code ScreenElementRoot.selfResume()} 之前：已接管的根节点不恢复渲染循环（画面已被盖住）；</li>
     *   <li>{@code MusicControlScreenElement.updateArtwork(Bitmap)} 之后：封面变化；</li>
     *   <li>{@code MamlView.sendCommand}：只观察 enterAod / exitAod / pause / resume。</li>
     * </ul>
     */
    private void installMusicCardHooks(@NonNull ClassLoader classLoader, @NonNull Class<?> music, @NonNull Class<?> root) {
        RearMusicCardHost.INSTANCE.install(module);
        Class<?> mamlView = findClass(MAML_VIEW, classLoader);
        Method init = mamlView == null ? null : findDeclaredMethod(mamlView, "initMamlview", Context.class, root);
        Method selfResume = findDeclaredMethod(root, "selfResume");
        if (init == null || selfResume == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Rear music card skipped: MamlView#initMamlview or selfResume not found");
            return;
        }
        boolean held = module.hookMethodIfPresent(selfResume, SCREEN_ELEMENT_ROOT + "#selfResume", chain -> {
            if (RearMusicCardHost.INSTANCE.shouldHoldPaused(chain.getThisObject())) return null;
            return chain.proceed();
        });
        if (!held) return;
        module.hookMethodIfPresent(init, MAML_VIEW + "#initMamlview", chain -> {
            Object result = chain.proceed();
            List<Object> args = chain.getArgs();
            Object rootObject = args.size() > 1 ? args.get(1) : null;
            if (rootObject != null) {
                Object element = RearLyricHost.stockElementOf(rootObject);
                if (element != null) {
                    RearMusicCardHost.INSTANCE.onMamlViewInit(chain.getThisObject(), rootObject, element);
                }
            }
            return result;
        });
        module.hookMethodIfPresent(findDeclaredMethod(music, "updateArtwork", Bitmap.class),
                MUSIC_CONTROL + "#updateArtwork", chain -> {
                    Object result = chain.proceed();
                    RearMusicCardHost.INSTANCE.onElementChanged(chain.getThisObject());
                    return result;
                });
        MamlCommandHook.addInterceptor(module, classLoader, (view, command, resend) -> {
            RearMusicCardHost.INSTANCE.onMamlCommand(view, command);
            return false;
        });
        module.log(Log.INFO, Constants.LOG_TAG, "Rear music card hooks installed");
    }

    /**
     * 新版背屏中心音乐卡片的沉浸式歌词页（MAML 稳定名）：
     * <ul>
     *   <li>{@code ResourceManager.getManifestRoot()} 之后：模板 DOM 交给根节点加载前放宽歌词页的应用名单，
     *       见 {@link NativeLyricTemplate}；</li>
     *   <li>{@code MusicControlScreenElement.handleLyric(MediaMetadata)} 之前：元数据里没有宿主能用的歌词时，
     *       换成带整首歌词 LRC 的元数据，见 {@link RearLyricHost#lyricMetadata}。</li>
     * </ul>
     * 旧版宿主没有这两处时跳过，背屏歌词照旧写歌名行和歌手行。
     */
    private void installNativeLyricHooks(@NonNull ClassLoader classLoader, @NonNull Class<?> music) {
        Class<?> resourceManager = findClass(RESOURCE_MANAGER, classLoader);
        Method manifestRoot = resourceManager == null ? null : findDeclaredMethod(resourceManager, "getManifestRoot");
        if (manifestRoot != null && Element.class.isAssignableFrom(manifestRoot.getReturnType())) {
            module.hookMethodIfPresent(manifestRoot, RESOURCE_MANAGER + "#getManifestRoot", chain -> {
                Object result = chain.proceed();
                RearLyricHost.patchTemplate(result);
                return result;
            });
        }
        boolean fed = module.hookMethodIfPresent(findDeclaredMethod(music, "handleLyric", MediaMetadata.class),
                MUSIC_CONTROL + "#handleLyric", chain -> {
                    List<Object> args = chain.getArgs();
                    Object replaced = args.size() == 1
                            ? RearLyricHost.lyricMetadata(chain.getThisObject(), args.get(0))
                            : null;
                    return replaced != null ? chain.proceed(new Object[]{replaced}) : chain.proceed();
                });
        if (fed) RearLyricHost.onNativeFeedHooked();
        boolean karaoke = installKaraokeHook(classLoader);
        module.log(Log.INFO, Constants.LOG_TAG, "Native lyric hooks: template="
                + (manifestRoot != null) + " feed=" + fed + " karaoke=" + karaoke);
    }

    /**
     * {@code TextScreenElement.doRender(Canvas)}：沉浸式歌词页的当前句有逐字时间时由模块逐字绘制，
     * 见 {@link RearLyricHost#beginKaraoke}；画不了时和其他 Text 元素一样交给宿主。
     */
    private boolean installKaraokeHook(@NonNull ClassLoader classLoader) {
        Class<?> text = findClass(TEXT_ELEMENT, classLoader);
        Method render = text == null ? null : findDeclaredMethod(text, "doRender", Canvas.class);
        return module.hookMethodIfPresent(render, TEXT_ELEMENT + "#doRender", chain -> {
            List<Object> args = chain.getArgs();
            Object element = chain.getThisObject();
            if (element != null && args.size() == 1 && args.get(0) instanceof Canvas canvas) {
                Object frame = RearLyricHost.beginKaraoke(element);
                if (frame != null && RearLyricHost.drawKaraoke(element, canvas, frame)) return null;
            }
            return chain.proceed();
        });
    }

    private void installAodCommandHook(@NonNull ClassLoader classLoader) {
        // MamlView#sendCommand 和视频壁纸共用一个 Hook。
        MamlCommandHook.addInterceptor(module, classLoader, RearLyricHost::beforeMamlCommand);
    }

    /** 卡片所在的模板有沉浸式歌词页（模板 DOM 已打过补丁）。 */
    private static boolean hasNativeLyricPage(@Nullable Object dom) {
        try {
            return dom instanceof Element element && NativeLyricTemplate.INSTANCE.hasNativePage(element);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 卡片 DOM 里能找到 {@code <Text name="album_artist_text">} 才是背屏自带的音乐卡片。 */
    private static boolean isStockCard(@Nullable Object dom) {
        if (!(dom instanceof Element element)) return false;
        try {
            NodeList texts = element.getElementsByTagName("Text");
            for (int i = 0; i < texts.getLength(); i++) {
                if (texts.item(i) instanceof Element text
                        && STOCK_ARTIST_TEXT.equals(text.getAttribute("name"))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // DOM 实现异常时按「不是自带卡片」处理：只写歌词变量，不动歌手行。
        }
        return false;
    }
}
