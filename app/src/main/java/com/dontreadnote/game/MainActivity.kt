package com.dontreadnote.game

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Главный экран: GameView + серенькие полупрозрачные кнопки (без градиентов).
 * Меню / HUD / записка / поражение / финал минуты / пауза.
 */
class MainActivity : AppCompatActivity(), GameView.GameListener {

    private lateinit var gameView: GameView
    private lateinit var hud: View
    private lateinit var hudTime: TextView
    private lateinit var hudCircle: TextView
    private lateinit var hudDist: TextView
    private lateinit var hudGap: TextView
    private lateinit var noteCard: View
    private lateinit var noteText: TextView
    private lateinit var noteBar: ProgressBar

    private lateinit var menuOverlay: View
    private lateinit var gameOverOverlay: View
    private lateinit var finaleOverlay: View
    private lateinit var pauseOverlay: View

    private lateinit var bestMenu: TextView
    private lateinit var bestBottom: TextView
    private lateinit var goStats: TextView
    private lateinit var finaleText: TextView
    private lateinit var soundBtn: Button

    private val sound = SoundManager()
    private var best = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("drn", Context.MODE_PRIVATE)
        best = prefs.getInt("best", 0)
        sound.enabled = prefs.getBoolean("sound", true)

        gameView = findViewById(R.id.gameView)
        hud = findViewById(R.id.hud)
        hudTime = findViewById(R.id.hudTime)
        hudCircle = findViewById(R.id.hudCircle)
        hudDist = findViewById(R.id.hudDist)
        hudGap = findViewById(R.id.hudGap)
        noteCard = findViewById(R.id.noteCard)
        noteText = findViewById(R.id.noteText)
        noteBar = findViewById(R.id.noteBar)

        menuOverlay = findViewById(R.id.menuOverlay)
        gameOverOverlay = findViewById(R.id.gameOverOverlay)
        finaleOverlay = findViewById(R.id.finaleOverlay)
        pauseOverlay = findViewById(R.id.pauseOverlay)

        bestMenu = findViewById(R.id.bestMenu)
        bestBottom = findViewById(R.id.bestBottom)
        goStats = findViewById(R.id.goStats)
        finaleText = findViewById(R.id.finaleText)
        soundBtn = findViewById(R.id.soundBtn)

        gameView.listener = this
        gameView.soundManager = sound

        findViewById<Button>(R.id.playBtn).setOnClickListener { startRun() }
        findViewById<Button>(R.id.retryBtn).setOnClickListener { startRun() }
        findViewById<Button>(R.id.goMenuBtn).setOnClickListener { toMenu() }
        findViewById<Button>(R.id.continueBtn).setOnClickListener {
            gameView.continueEndless()
            showOnly(null)
        }
        findViewById<Button>(R.id.finaleMenuBtn).setOnClickListener { toMenu() }
        findViewById<Button>(R.id.resumeBtn).setOnClickListener {
            gameView.resumeGame()
            showOnly(null)
        }
        findViewById<Button>(R.id.pauseMenuBtn).setOnClickListener { toMenu() }
        findViewById<Button>(R.id.menuBtnTop).setOnClickListener { toMenu() }
        findViewById<Button>(R.id.pauseBtn).setOnClickListener {
            if (gameView.state == GameView.State.PLAYING) {
                gameView.pauseGame()
                showOnly(pauseOverlay)
            } else if (gameView.state == GameView.State.PAUSED) {
                gameView.resumeGame()
                showOnly(null)
            }
        }
        soundBtn.setOnClickListener {
            sound.enabled = !sound.enabled
            prefs.edit().putBoolean("sound", sound.enabled).apply()
            updateSoundBtn()
            if (sound.enabled) sound.bonus()
        }

        updateSoundBtn()
        updateBestUI()
        toMenu()
    }

    override fun onPause() {
        super.onPause()
        if (gameView.state == GameView.State.PLAYING) {
            gameView.pauseGame()
            showOnly(pauseOverlay)
        }
    }

    private fun startRun() {
        gameView.startGame()
        showOnly(null)
        hud.visibility = View.VISIBLE
        noteCard.visibility = View.VISIBLE
        gameView.requestFocus()
    }

    private fun toMenu() {
        gameView.toMenu()
        showOnly(menuOverlay)
        hud.visibility = View.GONE
        noteCard.visibility = View.GONE
        updateBestUI()
    }

    private fun showOnly(visible: View?) {
        listOf(menuOverlay, gameOverOverlay, finaleOverlay, pauseOverlay).forEach {
            it.visibility = if (it === visible) View.VISIBLE else View.GONE
        }
    }

    private fun updateSoundBtn() {
        soundBtn.text = if (sound.enabled) getString(R.string.sound_on) else getString(R.string.sound_off)
    }

    private fun updateBestUI() {
        bestMenu.text = "Лучший рекорд: $best м"
        bestBottom.text = "Рекорд: $best м"
    }

    private fun saveBest(dist: Int) {
        if (dist > best) {
            best = dist
            getSharedPreferences("drn", Context.MODE_PRIVATE).edit().putInt("best", best).apply()
            updateBestUI()
        }
    }

    // ---------- GameListener ----------
    override fun onHud(timeSec: Float, circle: Int, distM: Int, gap: Int) {
        hudTime.text = fmtTime(timeSec)
        hudCircle.text = circle.toString()
        hudDist.text = "$distM м"
        hudGap.text = (if (gap <= 1) "Догоняет! " else "Отрыв: ") + "●".repeat(gap.coerceIn(0, 3)) + "○".repeat(3 - gap.coerceIn(0, 3))
    }

    override fun onNote(text: String, progress: Float, isSecret: Boolean) {
        noteText.text = text
        noteBar.progress = (progress * 100).toInt()
        noteCard.setBackgroundColor(if (isSecret) Color.parseColor("#222222") else Color.WHITE)
        noteText.setTextColor(if (isSecret) Color.WHITE else Color.parseColor("#222222"))
    }

    override fun onGameOver(distM: Int, circle: Int) {
        saveBest(distM)
        goStats.text = "Ты продержалась $distM м · Круг $circle · Рекорд: $best м"
        hud.visibility = View.GONE
        noteCard.visibility = View.GONE
        showOnly(gameOverOverlay)
    }

    override fun onFinale(distM: Int, circle: Int) {
        saveBest(distM)
        finaleText.text = "Круг $circle пройден · $distM м · Рекорд: $best м. Бежим дальше?"
        showOnly(finaleOverlay)
    }

    private fun fmtTime(s: Float): String {
        val m = (s / 60).toInt()
        val sec = (s % 60).toInt()
        return "$m:${sec.toString().padStart(2, '0')}"
    }

    companion object {
        @JvmStatic
        fun restart(context: Context) {
            val intent = Intent(context, MainActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
