package com.dontreadnote.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Настоящий 3-дорожный раннер в стиле Subway Surfers (псевдо-3D на Canvas).
 *
 * - 3 дорожки: свайп ◀ ▶ / стрелки — смена дорожки
 * - Прыжок: свайп ▲ / тап / пробел — через рюкзак
 * - Скольжение: свайп ▼ — под партой-барьером
 * - Стопка учебников — только уворот в сторону
 * - Лужа — скольжение + спотыкание
 * - Бонусы: наушники / лимонад (отрыв на шаг), листочки (+метры)
 * - Записка сверху (см. NoteTexts), пасхалка на 30-й секунде (100 мс),
 *   финал на 60-й секунде с конфетти, бесконечные круги.
 *
 * Стиль: плоские цвета, минимализм, без градиентов.
 */
class GameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface GameListener {
        fun onHud(timeSec: Float, circle: Int, distM: Int, gap: Int)
        fun onNote(text: String, progress: Float, isSecret: Boolean)
        fun onGameOver(distM: Int, circle: Int)
        fun onFinale(distM: Int, circle: Int)
    }

    enum class State { MENU, PLAYING, PAUSED, GAMEOVER, FINALE }
    enum class ObstacleType { BACKPACK, DESK_BARRIER, BOOKS_WALL, PUDDLE }
    enum class BonusKind { HEADPHONES, LEMONADE, NOTE_PICKUP }

    private data class Obstacle(
        val lane: Int,
        var z: Float,
        val type: ObstacleType,
        var hit: Boolean = false,
        var counted: Boolean = false
    )

    private data class Bonus(
        val lane: Int,
        var z: Float,
        val kind: BonusKind,
        var taken: Boolean = false,
        var bob: Float = Random.nextFloat() * 6f
    )

    private data class WallItem(var z: Float, val side: Int, val kind: Int)

    private data class Confetti(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var w: Float, var h: Float, var color: Int, var rot: Float, var vr: Float
    )

    var listener: GameListener? = null
    var soundManager: SoundManager? = null

    var state: State = State.MENU
        private set

    // --- Игровое состояние ---
    private var gameTime = 0f
    private var gap = 3 // 3..0, 0 = поймал
    private var playerLane = 0f // -1..1 плавно
    private var targetLane = 0
    private var jumpH = 0f
    private var jumpV = 0f
    private var jumps = 0
    private var grounded = true
    private var slideT = 0f
    private var slipT = 0f
    private var invulnT = 0f
    private var shakeT = 0f
    private var burstT = 0f
    private var flashAlpha = 0f
    private var runCycle = 0f
    private var bonusMeters = 0

    private val obstacles = mutableListOf<Obstacle>()
    private val bonuses = mutableListOf<Bonus>()
    private val wallItems = mutableListOf<WallItem>()
    private val confetti = mutableListOf<Confetti>()

    private var spawnT = 0.6f
    private var bonusT = 2.5f
    private var wallT = 0f
    private var easterEggCircle = -1
    private var easterEggPhase = 0 // 0 нет, 1 секрет, 2 "показалось"
    private var finaleShownCount = 0
    private var surrender = false
    private var lastNote = ""

    private val handler = Handler(Looper.getMainLooper())
    private var lastNano = 0L
    private val loop = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            val dt = if (lastNano == 0L) 0.016f else ((now - lastNano) / 1_000_000_000.0).toFloat()
            lastNano = now
            update(dt.coerceIn(0f, 0.033f))
            invalidate()
            handler.postDelayed(this, 16)
        }
    }

    // --- Паинты (плоские цвета) ---
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#222222")
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        handler.post(loop)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(loop)
    }

    // ---------- Публичное API ----------
    fun startGame() {
        gameTime = 0f
        gap = 3
        playerLane = 0f
        targetLane = 0
        jumpH = 0f; jumpV = 0f; jumps = 0; grounded = true
        slideT = 0f; slipT = 0f; invulnT = 0f; shakeT = 0f; burstT = 0f
        flashAlpha = 0f; bonusMeters = 0
        obstacles.clear(); bonuses.clear(); wallItems.clear(); confetti.clear()
        spawnT = 0.7f; bonusT = 2.5f; wallT = 0f
        easterEggCircle = -1; easterEggPhase = 0; finaleShownCount = 0
        surrender = false; lastNote = ""
        state = State.PLAYING
        soundManager?.page()
        notifyNote(force = true)
    }

    fun pauseGame() {
        if (state == State.PLAYING) state = State.PAUSED
    }

    fun resumeGame() {
        if (state == State.PAUSED) state = State.PLAYING
    }

    fun continueEndless() {
        obstacles.clear()
        bonuses.clear()
        spawnT = 1.2f
        surrender = false
        gap = minOf(3, gap + 1)
        state = State.PLAYING
        soundManager?.page()
    }

    fun toMenu() {
        state = State.MENU
        obstacles.clear(); bonuses.clear(); confetti.clear()
        surrender = false
    }

    fun moveLeft() {
        if (state != State.PLAYING) return
        targetLane = (targetLane - 1).coerceIn(-1, 1)
    }

    fun moveRight() {
        if (state != State.PLAYING) return
        targetLane = (targetLane + 1).coerceIn(-1, 1)
    }

    fun jump() {
        if (state != State.PLAYING || slipT > 0f) return
        if (grounded) {
            jumpV = 950f; grounded = false; jumps = 1
            soundManager?.jump()
        } else if (jumps < 2) {
            jumpV = 850f; jumps = 2
            soundManager?.doubleJump()
        }
    }

    fun slide() {
        if (state != State.PLAYING || slipT > 0f) return
        if (!grounded) {
            // В падении — быстро вниз, как в Subway Surfers.
            jumpV = -1400f
        }
        slideT = 0.7f
    }

    // ---------- helpers ----------
    private fun circle(): Int = (gameTime / 60f).toInt() + 1
    private fun timeInCircle(): Float = gameTime % 60f

    private fun speedZ(): Float {
        var s = 30f + (circle() - 1) * 6f + gameTime * 0.12f
        if (burstT > 0f) s += 10f
        if (slipT > 0f) s *= 0.55f
        return s.coerceAtMost(62f)
    }

    fun distM(): Int = (gameTime * 9f + (circle() - 1) * 40f + bonusMeters).toInt()

    private fun notifyNote(force: Boolean = false) {
        val t = timeInCircle()
        val c = circle()
        val txt = when (easterEggPhase) {
            1 -> NoteTexts.SECRET
            2 -> if (t < 32f) NoteTexts.AFTER_SECRET else NoteTexts.textFor(t, c)
            else -> NoteTexts.textFor(t, c)
        }
        if (force || txt != lastNote) {
            lastNote = txt
            if (easterEggPhase != 1) soundManager?.page()
        }
        listener?.onNote(txt, NoteTexts.progress(t), easterEggPhase == 1)
    }

    private fun doStumble() {
        gap--
        shakeT = 0.35f
        invulnT = 1.0f
        soundManager?.thud()
        if (gap <= 0) {
            state = State.GAMEOVER
            listener?.onGameOver(distM(), circle())
        }
    }

    private fun showFinale() {
        state = State.FINALE
        surrender = true
        soundManager?.fanfare()
        confetti.clear()
        val colors = listOf("#333333", "#777777", "#BBBBBB", "#E0E0E0", "#F5C518", "#FF8FA3")
        repeat(90) { i ->
            confetti.add(
                Confetti(
                    x = Random.nextFloat() * width,
                    y = -20f - Random.nextFloat() * 200f,
                    vx = (Random.nextFloat() - 0.5f) * 60f,
                    vy = 120f + Random.nextFloat() * 160f,
                    w = 6f + Random.nextFloat() * 6f,
                    h = 8f + Random.nextFloat() * 8f,
                    color = Color.parseColor(colors[i % colors.size]),
                    rot = Random.nextFloat() * 6.28f,
                    vr = (Random.nextFloat() - 0.5f) * 6f
                )
            )
        }
        listener?.onFinale(distM(), circle())
    }

    // ---------- Спавн ----------
    private fun spawnObstacle() {
        val c = circle()
        // Блокируем 1-2 дорожки, всегда оставляем свободную.
        val lanes = mutableListOf(-1, 0, 1).shuffled()
        val blockedCount = if (c == 1 && Random.nextFloat() < 0.6f) 1 else 2
        repeat(blockedCount) { idx ->
            val lane = lanes[idx]
            val r = Random.nextFloat()
            val type = when {
                r < 0.34f -> ObstacleType.BACKPACK
                r < 0.62f -> ObstacleType.DESK_BARRIER
                r < 0.84f -> ObstacleType.BOOKS_WALL
                else -> ObstacleType.PUDDLE
            }
            obstacles.add(Obstacle(lane, 105f + idx * 4f, type))
        }
    }

    private fun spawnBonus() {
        val lane = listOf(-1, 0, 1).random()
        val r = Random.nextFloat()
        val kind = when {
            r < 0.35f -> BonusKind.HEADPHONES
            r < 0.70f -> BonusKind.LEMONADE
            else -> BonusKind.NOTE_PICKUP
        }
        bonuses.add(Bonus(lane, 105f, kind))
    }

    // ---------- Update ----------
    private fun update(dt: Float) {
        when (state) {
            State.MENU -> {
                runCycle += dt * 6f
                // Фон медленно плывёт в меню.
                moveWorld(dt * 8f)
            }
            State.PLAYING -> updatePlaying(dt)
            State.FINALE -> {
                updateConfetti(dt)
                runCycle += dt * 2f
            }
            State.PAUSED, State.GAMEOVER -> Unit
        }
        if (flashAlpha > 0f) flashAlpha = (flashAlpha - dt * 6f).coerceAtLeast(0f)
    }

    private fun moveWorld(dz: Float) {
        for (w in wallItems) w.z -= dz
        wallItems.removeAll { it.z < -5f }
        wallT -= dz
        if (wallT <= 0f) {
            wallItems.add(WallItem(105f, if (Random.nextBoolean()) -1 else 1, Random.nextInt(4)))
            wallT = 14f
        }
    }

    private fun updatePlaying(dt: Float) {
        gameTime += dt
        runCycle += dt * (speedZ() / 5f)
        if (shakeT > 0f) shakeT -= dt
        if (invulnT > 0f) invulnT -= dt
        if (slipT > 0f) slipT -= dt
        if (burstT > 0f) burstT -= dt
        if (slideT > 0f) slideT -= dt

        // Дорожка: плавный переход.
        playerLane += (targetLane - playerLane) * minOf(1f, dt * 10f)

        // Прыжок.
        if (!grounded) {
            jumpH += jumpV * dt
            jumpV -= 2600f * dt
            if (jumpH <= 0f) {
                jumpH = 0f; jumpV = 0f; grounded = true; jumps = 0
            }
        }

        val dz = speedZ() * dt
        moveWorld(dz)

        // Спавн.
        spawnT -= dt
        if (spawnT <= 0f) {
            spawnObstacle()
            val c = circle()
            val base = when (c) {
                1 -> 1.15f
                2 -> 0.95f
                else -> 0.8f
            }
            spawnT = base + Random.nextFloat() * 0.7f
        }
        bonusT -= dt
        if (bonusT <= 0f) {
            spawnBonus()
            bonusT = 4f + Random.nextFloat() * 4f
        }

        // Пасхалка на 30-й секунде круга (100 мс).
        val t = timeInCircle()
        val c = circle()
        if (t >= 30f && easterEggCircle != c) {
            easterEggCircle = c
            easterEggPhase = 1
            flashAlpha = 0.9f
            soundManager?.glitch()
            notifyNote(force = true)
            handler.postDelayed({
                if (easterEggPhase == 1) {
                    easterEggPhase = 2
                    soundManager?.page()
                    notifyNote(force = true)
                }
            }, 100)
        }
        if (t > 32f && easterEggPhase == 2) easterEggPhase = 0

        // Финал минуты.
        if (gameTime >= 60f && finaleShownCount < (gameTime / 60f).toInt()) {
            finaleShownCount = (gameTime / 60f).toInt()
            showFinale()
            return
        }

        // Движение препятствий/бонусов.
        for (o in obstacles) o.z -= dz
        for (b in bonuses) {
            b.z -= dz
            b.bob += dt * 3f
        }
        obstacles.removeAll { it.z < -12f }
        bonuses.removeAll { it.z < -12f || it.taken }

        // Столкновения (окно у игрока).
        val pz = 14f
        val laneNow = playerLane.roundToInt()
        for (o in obstacles) {
            if (o.hit || o.counted) continue
            if (o.z < pz - 5f) {
                o.counted = true
                continue
            }
            if (abs(o.z - pz) > 4.5f) continue
            if (o.lane != laneNow) continue
            if (invulnT > 0f) continue
            when (o.type) {
                ObstacleType.BACKPACK -> {
                    if (jumpH < 55f) {
                        o.hit = true
                        doStumble()
                    }
                }
                ObstacleType.DESK_BARRIER -> {
                    if (slideT <= 0f) {
                        o.hit = true
                        doStumble()
                    }
                }
                ObstacleType.BOOKS_WALL -> {
                    o.hit = true
                    doStumble()
                }
                ObstacleType.PUDDLE -> {
                    if (grounded && jumpH < 10f) {
                        o.hit = true
                        slipT = 0.9f
                        soundManager?.slip()
                        doStumble()
                    }
                }
            }
            if (state != State.PLAYING) return
        }

        // Бонусы.
        for (b in bonuses) {
            if (b.taken) continue
            if (abs(b.z - pz) > 5f) continue
            if (b.lane != laneNow) continue
            b.taken = true
            burstT = 1.2f
            soundManager?.bonus()
            when (b.kind) {
                BonusKind.HEADPHONES, BonusKind.LEMONADE -> gap = minOf(3, gap + 1)
                BonusKind.NOTE_PICKUP -> bonusMeters += 15
            }
        }

        notifyNote()
        listener?.onHud(gameTime, circle(), distM(), gap)
    }

    private fun updateConfetti(dt: Float) {
        for (c in confetti) {
            c.x += c.vx * dt
            c.y += c.vy * dt
            c.rot += c.vr * dt
            if (c.y > height + 20f) {
                c.y = -20f
                c.x = Random.nextFloat() * width
            }
        }
    }

    // ---------- Перспектива ----------
    private fun horizonY(): Float = height * 0.34f
    private fun persp(z: Float): Float = (1f - z / 115f).coerceIn(0.12f, 1.25f)
    private fun groundYFor(z: Float): Float = horizonY() + (height - horizonY()) * persp(z)
    private fun laneX(lane: Float, z: Float): Float {
        val spread = width * 0.16f
        return width / 2f + lane * spread * persp(z)
    }

    // ---------- Отрисовка ----------
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        canvas.save()
        if (shakeT > 0f) {
            canvas.translate((Random.nextFloat() - 0.5f) * 10f, (Random.nextFloat() - 0.5f) * 8f)
        }
        drawBackground(canvas)

        // Дальние -> ближние.
        val sortedObstacles = obstacles.sortedByDescending { it.z }
        val sortedBonuses = bonuses.sortedByDescending { it.z }
        for (b in sortedBonuses) drawBonus(canvas, b)
        for (o in sortedObstacles) drawObstacle(canvas, o)

        // Преследователь дальше (выше/меньше), Крис ближе.
        val pz = 14f
        val chaserZ = pz + gap * 5f
        val chaserScale = persp(chaserZ)
        val blink = invulnT > 0f && (System.currentTimeMillis() / 90) % 2 == 0L
        if (!blink) {
            drawRunner(
                canvas,
                laneX(playerLane, chaserZ),
                groundYFor(chaserZ),
                chaserScale,
                skin = "#F2C9A0", hair = "#222222", shirt = "#E74C3C", pants = "#333333",
                isKris = false, surrender = surrender, sliding = false, jumping = false
            )
            drawRunner(
                canvas,
                laneX(playerLane, pz),
                groundYFor(pz) - jumpH * persp(pz),
                persp(pz),
                skin = "#FFE0BD", hair = "#8B5A2B", shirt = "#2471A3", pants = "#1A5276",
                isKris = true, surrender = false, sliding = slideT > 0f, jumping = !grounded
            )
        }

        if (state == State.PLAYING && gameTime < 3f) {
            textPaint.textSize = 13f * densityScale()
            textPaint.color = Color.parseColor("#333333")
            canvas.drawText("Свайп ◀ ▶ — дорожка · ▲ — прыжок · ▼ — скольжение", width / 2f, height - 14f, textPaint)
        }
        canvas.restore()

        if (state == State.FINALE) drawConfetti(canvas)
        if (flashAlpha > 0f) {
            paint.color = Color.argb((flashAlpha * 255).toInt(), 255, 255, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
    }

    private fun densityScale(): Float = (width / 960f).coerceIn(0.6f, 1.2f)

    private fun drawBackground(canvas: Canvas) {
        val hy = horizonY()
        // Стена.
        paint.color = Color.parseColor("#F4F4F1")
        canvas.drawRect(0f, 0f, width.toFloat(), hy, paint)
        // Пол.
        paint.color = Color.parseColor("#CFCFCA")
        canvas.drawRect(0f, hy, width.toFloat(), height.toFloat(), paint)
        // Боковые стены (трапеции).
        paint.color = Color.parseColor("#E8E8E4")
        val cx = width / 2f
        // Левая стена: от края до vanishing point.
        val wallPath = android.graphics.Path()
        wallPath.moveTo(0f, 0f); wallPath.lineTo(cx - width * 0.06f, hy)
        wallPath.lineTo(cx - width * 0.22f, height.toFloat()); wallPath.lineTo(0f, height.toFloat())
        wallPath.close()
        canvas.drawPath(wallPath, paint)
        val wallPath2 = android.graphics.Path()
        wallPath2.moveTo(width.toFloat(), 0f); wallPath2.lineTo(cx + width * 0.06f, hy)
        wallPath2.lineTo(cx + width * 0.22f, height.toFloat()); wallPath2.lineTo(width.toFloat(), height.toFloat())
        wallPath2.close()
        canvas.drawPath(wallPath2, paint)

        // Линии дорожек.
        paint.color = Color.parseColor("#BDBDB8")
        paint.strokeWidth = 2f
        for (lane in listOf(-1f, 0f, 1f)) {
            val xTop = laneX(lane, 100f)
            val xBot = laneX(lane, 0f)
            canvas.drawLine(xTop, hy, xBot, height.toFloat(), paint)
        }
        paint.strokeWidth = 1f

        // Элементы коридора на стенах.
        for (w in wallItems.sortedByDescending { it.z }) drawWallItem(canvas, w)
    }

    private fun drawWallItem(canvas: Canvas, w: WallItem) {
        val s = persp(w.z)
        val y = groundYFor(w.z)
        val wallX = if (w.side < 0) width * 0.02f else width * 0.98f - 90f * s
        val ww = 90f * s
        val hh = 170f * s
        val top = y - hh
        when (w.kind) {
            0 -> { // дверь класса
                paint.color = Color.WHITE
                canvas.drawRect(wallX, top, wallX + ww, y, paint)
                paint.color = Color.parseColor("#333333")
                textPaint.textSize = 11f * s * densityScale()
                canvas.drawText("КЛАСС", wallX + ww / 2f, top + 16f * s, textPaint)
            }
            1 -> { // шкафчики
                paint.color = Color.parseColor("#D5D5D0")
                canvas.drawRect(wallX, top, wallX + ww, y, paint)
                paint.color = Color.parseColor("#BCBCB6")
                canvas.drawLine(wallX + ww / 3f, top, wallX + ww / 3f, y, paint)
                canvas.drawLine(wallX + 2f * ww / 3f, top, wallX + 2f * ww / 3f, y, paint)
            }
            2 -> { // окно
                paint.color = Color.WHITE
                canvas.drawRect(wallX, top, wallX + ww, top + hh * 0.6f, paint)
                paint.color = Color.parseColor("#EEF2F5")
                canvas.drawRect(wallX + 3f, top + 3f, wallX + ww - 3f, top + hh * 0.6f - 3f, paint)
            }
            else -> { // доска
                paint.color = Color.parseColor("#2F3A3A")
                canvas.drawRect(wallX, top, wallX + ww, top + hh * 0.7f, paint)
                paint.color = Color.WHITE
                textPaint.textSize = 10f * s * densityScale()
                canvas.drawText("Don't Read", wallX + ww / 2f, top + 14f * s, textPaint)
                canvas.drawText("the Note >3", wallX + ww / 2f, top + 26f * s, textPaint)
            }
        }
    }

    private fun drawObstacle(canvas: Canvas, o: Obstacle) {
        val s = persp(o.z)
        val x = laneX(o.lane.toFloat(), o.z)
        val gy = groundYFor(o.z)
        when (o.type) {
            ObstacleType.BACKPACK -> {
                val w = 52f * s; val h = 44f * s
                paint.color = Color.parseColor("#3A4A6B")
                canvas.drawRect(x - w / 2f, gy - h, x + w / 2f, gy, paint)
                paint.color = Color.parseColor("#2C3A55")
                canvas.drawRect(x - w / 2f + 6f * s, gy - h + 8f * s, x + w / 2f - 6f * s, gy - 6f * s, paint)
                paint.color = Color.parseColor("#F5C518")
                canvas.drawRect(x - w / 2f + 8f * s, gy - h + 3f * s, x + w / 2f - 8f * s, gy - h + 9f * s, paint)
            }
            ObstacleType.DESK_BARRIER -> {
                // Барьер сверху: проскользнуть под ним.
                val w = 110f * s
                val top = gy - 95f * s
                val barH = 26f * s
                paint.color = Color.parseColor("#8A6D4B")
                canvas.drawRect(x - w / 2f, top, x + w / 2f, top + barH, paint)
                paint.color = Color.parseColor("#6E5638")
                canvas.drawRect(x - w / 2f, top, x - w / 2f + 8f * s, gy, paint)
                canvas.drawRect(x + w / 2f - 8f * s, top, x + w / 2f, gy, paint)
                paint.color = Color.WHITE
                textPaint.textSize = 10f * s * densityScale()
                canvas.drawText("ПАРТА ↓", x, top + barH / 2f + 4f * s, textPaint)
            }
            ObstacleType.BOOKS_WALL -> {
                val w = 70f * s; val h = 85f * s
                paint.color = Color.parseColor("#C0392B")
                canvas.drawRect(x - w / 2f, gy - h, x + w / 2f, gy - h + 16f * s, paint)
                paint.color = Color.parseColor("#2471A3")
                canvas.drawRect(x - w / 2f + 4f * s, gy - h + 16f * s, x + w / 2f - 4f * s, gy - h + 32f * s, paint)
                paint.color = Color.parseColor("#8A6D4B")
                canvas.drawRect(x - w / 2f, gy - h + 32f * s, x + w / 2f, gy, paint)
                paint.color = Color.WHITE
                textPaint.textSize = 9f * s * densityScale()
                canvas.drawText("УЧЕБНИКИ", x, gy - h + 12f * s, textPaint)
            }
            ObstacleType.PUDDLE -> {
                val w = 110f * s
                paint.color = Color.parseColor("#7FB3D5")
                canvas.drawOval(RectF(x - w / 2f, gy - 7f * s, x + w / 2f, gy + 3f * s), paint)
                paint.color = Color.parseColor("#333333")
                textPaint.textSize = 10f * s * densityScale()
                canvas.drawText("ЛУЖА", x, gy - 12f * s, textPaint)
            }
        }
    }

    private fun drawBonus(canvas: Canvas, b: Bonus) {
        val s = persp(b.z)
        val x = laneX(b.lane.toFloat(), b.z)
        val gy = groundYFor(b.z) - 45f * s + sin(b.bob) * 4f * s
        when (b.kind) {
            BonusKind.HEADPHONES -> {
                paint.color = Color.parseColor("#222222")
                paint.strokeWidth = 4f * s
                canvas.drawArc(RectF(x - 16f * s, gy - 18f * s, x + 16f * s, gy + 10f * s), 180f, 180f, false, paint)
                paint.strokeWidth = 1f
                canvas.drawRect(x - 20f * s, gy - 4f * s, x - 10f * s, gy + 12f * s, paint)
                canvas.drawRect(x + 10f * s, gy - 4f * s, x + 20f * s, gy + 12f * s, paint)
            }
            BonusKind.LEMONADE -> {
                paint.color = Color.parseColor("#F5C518")
                canvas.drawRect(x - 10f * s, gy - 14f * s, x + 10f * s, gy + 14f * s, paint)
                paint.color = Color.parseColor("#E74C3C")
                canvas.drawRect(x - 10f * s, gy - 2f * s, x + 10f * s, gy + 4f * s, paint)
                paint.color = Color.parseColor("#333333")
                canvas.drawLine(x + 4f * s, gy - 14f * s, x + 10f * s, gy - 22f * s, paint)
            }
            BonusKind.NOTE_PICKUP -> {
                paint.color = Color.WHITE
                canvas.drawRect(x - 12f * s, gy - 16f * s, x + 12f * s, gy + 16f * s, paint)
                paint.color = Color.parseColor("#CCCCCC")
                paint.strokeWidth = 1f
                canvas.drawRect(x - 12f * s, gy - 16f * s, x + 12f * s, gy + 16f * s, paint)
                paint.color = Color.parseColor("#333333")
                textPaint.textSize = 11f * s * densityScale()
                canvas.drawText(">3", x, gy + 4f * s, textPaint)
            }
        }
    }

    private fun drawRunner(
        canvas: Canvas,
        x: Float, groundY: Float, scale: Float,
        skin: String, hair: String, shirt: String, pants: String,
        isKris: Boolean, surrender: Boolean, sliding: Boolean, jumping: Boolean
    ) {
        val u = scale * densityScale() * 1.6f
        val bob = if (!jumping && !surrender && !sliding) abs(sin(runCycle * 2f)) * 3f * u else 0f
        val stumble = if (shakeT > 0f && isKris) sin(System.currentTimeMillis() / 40f) * 3f * u else 0f
        canvas.save()
        canvas.translate(x + stumble, groundY - bob)
        if (sliding) {
            canvas.rotate(18f)
            canvas.translate(0f, 10f * u)
        }

        // Ноги.
        paint.color = Color.parseColor(pants)
        paint.strokeWidth = 7f * u
        paint.strokeCap = Paint.Cap.ROUND
        val swing = if (!jumping && !surrender && !sliding) sin(runCycle * 2f) * 10f * u else 0f
        canvas.drawLine(0f, -28f * u, swing, 0f, paint)
        canvas.drawLine(0f, -28f * u, -swing, 0f, paint)

        // Тело.
        paint.color = Color.parseColor(shirt)
        val bodyRect = RectF(-13f * u, -58f * u, 13f * u, -26f * u)
        canvas.drawRoundRect(bodyRect, 7f * u, 7f * u, paint)

        // Голова.
        paint.color = Color.parseColor(skin)
        canvas.drawCircle(0f, -70f * u, 13f * u, paint)
        paint.color = Color.parseColor(hair)
        canvas.drawArc(RectF(-13f * u, -83f * u, 13f * u, -57f * u), 180f, 180f, true, paint)
        if (isKris) canvas.drawRect(-13f * u, -74f * u, 13f * u, -68f * u, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(5f * u, -70f * u, 1.8f * u, paint)

        // Руки.
        paint.color = Color.parseColor(skin)
        paint.strokeWidth = 6f * u
        if (surrender) {
            canvas.drawLine(-8f * u, -52f * u, -20f * u, -72f * u, paint)
            canvas.drawLine(8f * u, -52f * u, 20f * u, -72f * u, paint)
        } else if (isKris) {
            canvas.drawLine(8f * u, -50f * u, 20f * u, -42f * u, paint)
            paint.color = Color.WHITE
            canvas.drawRect(18f * u, -52f * u, 34f * u, -40f * u, paint)
            paint.color = Color.parseColor("#CCCCCC")
            paint.strokeWidth = 1f
            canvas.drawRect(18f * u, -52f * u, 34f * u, -40f * u, paint)
            paint.color = Color.parseColor("#333333")
            textPaint.textSize = 8f * u
            canvas.drawText(">3", 26f * u, -43f * u, textPaint)
        } else {
            canvas.drawLine(8f * u, -50f * u, 24f * u, -46f * u, paint)
            canvas.drawLine(-8f * u, -50f * u, -14f * u, -34f + swing * 0.5f, paint)
        }
        canvas.restore()

        // Подпись над преследователем.
        if (!isKris && !surrender && gap <= 2) {
            paint.color = Color.parseColor("#333333")
            textPaint.textSize = 14f * u
            canvas.drawText(if (gap == 2) ">3" else ">3 !", x, groundY - 100f * u, textPaint)
        }
        if (surrender) {
            paint.color = Color.parseColor("#333333")
            textPaint.textSize = 14f * u
            canvas.drawText("<3", x, groundY - 100f * u, textPaint)
        }
    }

    private fun drawConfetti(canvas: Canvas) {
        for (c in confetti) {
            canvas.save()
            canvas.translate(c.x, c.y)
            canvas.rotate(c.rot * 57.3f)
            paint.color = c.color
            canvas.drawRect(-c.w / 2f, -c.h / 2f, c.w / 2f, c.h / 2f, paint)
            canvas.restore()
        }
    }

    // ---------- Управление: свайпы + клавиатура ----------
    private var downX = 0f
    private var downY = 0f
    private var swiped = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; swiped = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swiped && state == State.PLAYING) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (abs(dx) > 48f || abs(dy) > 48f) {
                        swiped = true
                        handleSwipe(dx, dy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!swiped && state == State.PLAYING) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (abs(dx) < 30f && abs(dy) < 30f) jump()
                    else handleSwipe(dx, dy)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleSwipe(dx: Float, dy: Float) {
        if (abs(dx) > abs(dy)) {
            if (dx > 0) moveRight() else moveLeft()
        } else {
            if (dy > 0) slide() else jump()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (state != State.PLAYING) return super.onKeyDown(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> { moveLeft(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> { moveRight(); true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_SPACE -> { jump(); true }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> { slide(); true }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}
