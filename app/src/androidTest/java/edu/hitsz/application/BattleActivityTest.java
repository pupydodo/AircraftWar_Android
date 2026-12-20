package edu.hitsz.application;

import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import edu.hitsz.aircraftwar.R;

import static org.junit.Assert.assertTrue;

/** 直接驱动界面回调，独立验证倒数、实际游戏线程停机和存活玩家的结算显示。 */
public class BattleActivityTest {
    @Test
    public void timeUpKeepsRemainingHpAndDisplaysDraw() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent intent = BattleActivity.newIntent(instrumentation.getTargetContext(), Difficulty.EASY, false);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        BattleActivity activity = (BattleActivity) instrumentation.startActivitySync(intent);
        try {
            instrumentation.runOnMainSync(() -> activity.onBattleStart(60));
            // 等待预备倒数结束并实际挂载 SurfaceView。
            long deadline = android.os.SystemClock.uptimeMillis() + 8000;
            boolean[] ready = {false};
            while (!ready[0] && android.os.SystemClock.uptimeMillis() < deadline) {
                android.os.SystemClock.sleep(100);
                instrumentation.runOnMainSync(() -> ready[0] = hasText(activity.getWindow().getDecorView(),
                        activity.getString(R.string.battle_clock, 1, 0)));
            }
            assertTrue("Gameplay clock missing", ready[0]);
            instrumentation.runOnMainSync(() -> {
                View root = activity.getWindow().getDecorView();
                activity.onTimeChanged(9);
                assertTrue(hasText(root, activity.getString(R.string.battle_clock, 0, 9)));
                activity.onTimeChanged(0);
                BattleState mine = activity.freezeGame();
                assertTrue(mine.hp() > 0);
                activity.onResult(mine, new BattleState(mine.score(), 150), true);
                assertTrue(hasText(root, activity.getString(R.string.battle_time_up)));
                assertTrue(hasText(root, activity.getString(R.string.battle_draw)));
                assertTrue(hasText(root, activity.getString(R.string.battle_alive, mine.hp())));
                assertTrue(hasText(root, activity.getString(R.string.battle_alive, 150)));
            });
        } finally {
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    private static boolean hasText(View view, String expected) {
        if (view instanceof TextView text) {
            return expected.contentEquals(text.getText());
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasText(group.getChildAt(i), expected)) {
                    return true;
                }
            }
        }
        return false;
    }
}
