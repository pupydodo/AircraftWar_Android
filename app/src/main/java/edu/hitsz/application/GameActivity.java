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
import android.widget.Toast;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import okhttp3.Call;

public final class GameActivity extends AircraftWarActivity {
    private static final String EXTRA_MODE = "edu.hitsz.aircraftwar.extra.DIFFICULTY";
    private static final String EXTRA_AUDIO = "edu.hitsz.aircraftwar.extra.SOUND";
    private static final String EXTRA_HOST = "edu.hitsz.aircraftwar.extra.HOST";

    private Difficulty difficulty;
    private boolean soundEnabled;
    private boolean resumed;
    private BaseGame gameView;
    private HostRoom room;
    private int gameId;

    private int resultScore;
    private long resultTime;
    private int durationSeconds;
    private boolean scoreSaved;
    private boolean uploaded;
    private Call upload;
    private EditText nameInput;
    private Button saveScoreButton;
    private Button uploadButton;

    /** 创建指向游戏页的显式 Intent，附带难度枚举名和音效开关。 */
    static Intent newIntent(Context context, Difficulty difficulty, boolean soundEnabled) {
        return new Intent(context, GameActivity.class)
                .putExtra(EXTRA_MODE, difficulty.name())
                .putExtra(EXTRA_AUDIO, soundEnabled);
    }

    static Intent hostIntent(Context context, Difficulty difficulty, boolean soundEnabled) {
        return newIntent(context, difficulty, soundEnabled).putExtra(EXTRA_HOST, true);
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
            durationSeconds = savedState.getInt("duration");
            scoreSaved = savedState.getBoolean("saved");
            uploaded = savedState.getBoolean("uploaded");
            showResult(savedState.getString("name", ""));
        } else {
            prepareGame();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (nameInput != null) {
            state.putBoolean("result", true);
            state.putInt("score", resultScore);
            state.putLong("time", resultTime);
            state.putInt("duration", durationSeconds);
            state.putBoolean("saved", scoreSaved);
            state.putBoolean("uploaded", uploaded);
            state.putString("name", nameInput.getText().toString());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (gameView != null) {
            if (room != null) {
                room.setPaused(false);
            }
            gameView.resume();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (gameView != null) {
            gameView.pause();
            if (room != null) {
                room.setPaused(true);
            }
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releaseGame();
        super.onDestroy();
    }

    private void prepareGame() {
        releaseGame();
        nameInput = null;
        saveScoreButton = null;
        uploadButton = null;
        if (getIntent().getBooleanExtra(EXTRA_HOST, false)) {
            room = new HostRoom(this, difficulty, this::startGame);
            room.open();
        } else {
            startGame();
        }
    }

    /** 单机直接开始，开房时等房主确认后再启动游戏循环。 */
    private void startGame() {
        int id = ++gameId;
        gameView = new BaseGame(this, difficulty, soundEnabled, (score, seconds) -> {
            if (gameId == id && nameInput == null && !isFinishing()) {
                if (room != null) {
                    room.end(score);
                    room = null;
                }
                resultScore = score;
                resultTime = System.currentTimeMillis();
                durationSeconds = seconds;
                scoreSaved = false;
                uploaded = false;
                showResult("");
            }
        }, room == null ? null : room::publish);
        if (room == null) {
            present(gameView);
        } else {
            room.showGame(gameView);
        }
        if (resumed) {
            gameView.resume();
        }
    }

    private void releaseGame() {
        if (upload != null) {
            upload.cancel();
            upload = null;
        }
        if (gameView != null) {
            // 先更新对局编号，让旧视图的结束回调无法通过编号检查。
            gameId++;
            gameView.release();
            gameView = null;
        }
        if (room != null) {
            room.close();
            room = null;
        }
    }

    private void showResult(String player) {
        LinearLayout content = createPageContent();
        addHeading(content, R.string.game_over, 34);
        content.addView(text(getString(R.string.result_score, difficulty.getDisplayName(), resultScore),
                24, ACCENT, true), block(8));
        content.addView(text(getString(R.string.game_duration, durationSeconds),
                16, SECONDARY_TEXT, false), block(4));

        nameInput = new EditText(this);
        nameInput.setHint(R.string.player_name);
        nameInput.setSingleLine(true);
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameInput.setText(player);
        nameInput.setMinHeight(dp(48));
        content.addView(nameInput, block(16));
        saveScoreButton = button(R.string.save_score, false, this::saveScore);
        uploadButton = button(R.string.upload_score, false, this::requestUpload);
        LinearLayout actions = new LinearLayout(this);
        actions.addView(saveScoreButton, new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, WRAP, 1);
        right.leftMargin = dp(8);
        actions.addView(uploadButton, right);
        content.addView(actions, block(6));
        updateActions();
        int replay = getIntent().getBooleanExtra(EXTRA_HOST, false)
                ? R.string.room_replay : R.string.replay;
        content.addView(button(replay, true, this::prepareGame), block(14));
        content.addView(button(R.string.main_menu, false, this::finish), block(6));
        // 用榜单页面替换游戏画面，结束音效继续播放。
        addScoreList(content, difficulty, 24);
    }

    private String readPlayerName() {
        String name = nameInput.getText().toString().trim();
        if (name.chars().allMatch(Character::isWhitespace)) {
            nameInput.requestFocus();
            nameInput.setError(getString(R.string.player_name_required));
            return null;
        }
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.ime());
        }
        return name;
    }

    private void saveScore() {
        String name = readPlayerName();
        if (name != null && addScore(difficulty, name, resultScore, resultTime)) {
            scoreSaved = true;
            updateActions();
            showLeaderboard(false);
        }
    }

    private void requestUpload() {
        String name = readPlayerName();
        if (name == null || uploaded || upload != null) {
            return;
        }
        withServerPermission(() -> {
            upload = GameServer.configured(this).uploadScore(name, difficulty, resultScore, durationSeconds,
                    () -> finishUpload(true), () -> finishUpload(false));
            updateActions();
        }, () -> Toast.makeText(this, R.string.server_permission_denied, Toast.LENGTH_LONG).show());
    }

    private void finishUpload(boolean success) {
        upload = null;
        uploaded = success;
        updateActions();
        if (success) {
            showLeaderboard(true);
        } else {
            uploadButton.setText(R.string.retry_upload);
            Toast.makeText(this, R.string.upload_error, Toast.LENGTH_LONG).show();
        }
    }

    /** 本地保存与上传分别记账，任一成功后锁定同一局的昵称。 */
    private void updateActions() {
        nameInput.setEnabled(!scoreSaved && !uploaded && upload == null);
        saveScoreButton.setEnabled(!scoreSaved);
        saveScoreButton.setText(scoreSaved ? R.string.score_saved : R.string.save_score);
        uploadButton.setEnabled(!uploaded && upload == null);
        if (upload != null) {
            uploadButton.setText(R.string.uploading);
        } else {
            uploadButton.setText(uploaded ? R.string.uploaded : R.string.upload_score);
        }
    }
}
