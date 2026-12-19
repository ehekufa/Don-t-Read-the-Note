package com.dontreadnote.game

/**
 * Тексты записки по сценарию из Igra.md.
 * Круг = 60 секунд. Пасхалка на 30-й секунде каждого круга (100 мс).
 */
object NoteTexts {

    const val SECRET = "Крис, извини что пишу, но ты мне нравишься <3"
    const val AFTER_SECRET = "Ой, показалось... беги дальше! >3"

    fun textFor(timeInCircle: Float, circle: Int): String {
        return when (circle) {
            1 -> when {
                timeInCircle < 10f -> "Эй, верни обратно, это вообще-то секрет! >3"
                timeInCircle < 20f -> "Стой, не читай на бегу, споткнёшься же >3"
                timeInCircle < 30f -> "Ладно, раз уж ты всё равно не отдаёшь..."
                timeInCircle < 45f -> "Учёба и оценки — фигня, зато ты самая прикольная девчонка."
                else -> "Я специально сделал эту игру для тебя, чтобы ты могла играть каждый день."
            }
            2 -> when {
                timeInCircle < 10f -> "Ого, ты ещё бежишь?! Ну держись, теперь быстрее >3"
                timeInCircle < 20f -> "Вторая перемена! Препятствий больше, не зевай >3"
                timeInCircle < 30f -> "Держись, я почти сдался... почти."
                timeInCircle < 45f -> "Ты самая прикольная, помнишь? Беги дальше <3"
                else -> "Ещё круг — и новый рекорд. Я верю в тебя!"
            }
            else -> when {
                timeInCircle < 15f -> "Круг $circle — режим легенды! Ты лучшая >3"
                timeInCircle < 30f -> "Легенды не останавливаются. Беги!"
                timeInCircle < 45f -> "Ещё чуть-чуть до следующей минуты <3"
                else -> "Круг $circle почти пройден. Ты супер!"
            }
        }
    }

    /** Прогресс 0..1 до следующей фразы (10 секунд). */
    fun progress(timeInCircle: Float): Float {
        val stage = (timeInCircle / 10f).toInt()
        return ((timeInCircle - stage * 10f) / 10f).coerceIn(0f, 1f)
    }
}
