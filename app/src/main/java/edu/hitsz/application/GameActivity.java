package edu.hitsz.application;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import edu.hitsz.aircraftwar.R;

public final class GameActivity extends AircraftWarActivity {
    private static final String EXTRA_MODE = "edu.hitsz.aircraftwar.extra.DIFFICULTY";
    private static final String EXTRA_AUDIO = "edu.hitsz.aircraftwar.extra.SOUND";

    private Difficulty difficulty;
    private boolean soundEnabled;
    private boolean resumed;
    private BaseGame gameView;
    private int gameId;

    private int resultScore;
    private long resultTime;
    private boolean scoreSaved;
    private EditText nameInput;
    private Button saveScoreButton;

    /** 创建指向游戏页的显式 Intent，附带难度枚举名和音效开关。 */
    static Intent newIntent(Context context, Difficulty difficulty, boolean soundEnabled) {
        return new Intent(context, GameActivity.class)
                .putExtra(EXTRA_MODE, difficulty.name())
                .putExtra(EXTRA_AUDIO, soundEnabled);
    }

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        Intent intent = getIntent();
        String mode = intent.getStringExtra(EXTRA_MODE);
        difficulty = mode == null ? Difficulty.EASY : Difficulty.valueOf(mode);
        soundEnabled = intent.getBooleanExtra(EXTRA_AUDIO, true);

        if (savedState != null && savedState.getBoolean("result")) {
            resultScore = savedState.getInt("score");
            resultTime = savedState.getLong("time");
            scoreSaved = savedState.getBoolean("saved");
            showResult(savedState.getString("name", ""));
        } else {
            startGame();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (nameInput != null) {
            state.putBoolean("result", true);
            state.putInt("score", resultScore);
            state.putLong("time", resultTime);
            state.putBoolean("saved", scoreSaved);
            state.putString("name", nameInput.getText().toString());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (gameView != null) {
            gameView.resume();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (gameView != null) {
            gameView.pause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releaseGame();
        super.onDestroy();
    }

    /** 按当前设置创建新一局，并把游戏的 SurfaceView 挂到页面上。 */
    private void startGame() {
        releaseGame();
        nameInput = null;
        saveScoreButton = null;
        int id = ++gameId;
        gameView = new BaseGame(this, difficulty, soundEnabled, score -> { //回调函数
            if (gameId == id && nameInput == null && !isFinishing()) {
                resultScore = score;
                resultTime = System.currentTimeMillis();
                scoreSaved = false;
                showResult("");
            }
        });
        present(gameView);
        if (resumed) {
            gameView.resume();
        }
    }

    private void releaseGame() {
        if (gameView != null) {
            // 先更新对局编号，让旧视图的结束回调无法通过编号检查。
            gameId++;
            gameView.release();
            gameView = null;
        }
    }

    private void showResult(String player) {
        LinearLayout content = createPageContent();
        addHeading(content, R.string.game_over, 34);
        content.addView(text(getString(R.string.result_score, difficulty.getDisplayName(), resultScore),
                24, ACCENT, true), block(8));

        nameInput = new EditText(this);
        nameInput.setHint(R.string.player_name);
        nameInput.setSingleLine(true);
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameInput.setText(player);
        nameInput.setMinHeight(dp(48));
        content.addView(nameInput, block(16));
        saveScoreButton = button(R.string.save_score, false, this::saveScore);
        if (scoreSaved) {
            markScoreSaved();
        }
        content.addView(saveScoreButton, block(6));
        content.addView(button(R.string.replay, true, this::startGame), block(14));
        content.addView(button(R.string.main_menu, false, this::finish), block(6));
        // 用榜单页面替换游戏画面，结束音效继续播放。
        addScoreList(content, difficulty, 24);
    }

    /** 校验昵称，保存本局成绩，并在保存成功后刷新榜单。 */
    private void saveScore() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            nameInput.requestFocus();
            nameInput.setError(getString(R.string.player_name_required));
            return;
        }
        if (!addScore(difficulty, name, resultScore, resultTime)) {
            return;
        }
        markScoreSaved();
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.ime());
        }
        refreshScores();
    }

    private void markScoreSaved() {
        scoreSaved = true;
        nameInput.setEnabled(false);
        saveScoreButton.setText(R.string.score_saved);
        saveScoreButton.setEnabled(false);
    }
}
