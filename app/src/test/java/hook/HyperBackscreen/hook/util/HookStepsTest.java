package hook.HyperBackscreen.hook.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class HookStepsTest {
    private final ClassLoader loader = getClass().getClassLoader();
    private final List<String> ran = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();

    private void run(HookSteps steps) {
        ran.clear();
        failed.clear();
        steps.run(loader, (name, error) -> failed.add(name));
    }

    @Test
    public void aFailingStepDoesNotStopTheOthers() {
        HookSteps steps = new HookSteps()
                .add("first", l -> ran.add("first"))
                .add("broken", l -> {
                    throw new NoClassDefFoundError("host class");
                })
                .add("last", l -> ran.add("last"));

        run(steps);

        assertEquals(List.of("first", "last"), ran);
        assertEquals(List.of("broken"), failed);
        assertEquals("broken", steps.pendingNames());
    }

    @Test
    public void finishedStepsAreNotRepeatedAndTheRestAreRetried() {
        boolean[] visible = {false};
        HookSteps steps = new HookSteps()
                .add("once", l -> ran.add("once"))
                .addWhenReady("later", l -> {
                    ran.add("later");
                    return visible[0];
                });

        run(steps);
        assertFalse(steps.isDone());
        visible[0] = true;
        run(steps);
        assertEquals(List.of("later"), ran);
        assertTrue(steps.isDone());
        run(steps);
        assertTrue(ran.isEmpty());
    }

    @Test
    public void duplicateNamesAreRejected() {
        HookSteps steps = new HookSteps().add("same", l -> { });
        assertThrows(IllegalArgumentException.class, () -> steps.add("same", l -> { }));
    }
}
