package com.teamcargo.pomogayka

import kotlin.random.Random

/** Случайное число в диапазоне [from, until). */
internal fun rndF(from: Float, until: Float) = from + Random.nextFloat() * (until - from)

/**
 * Интересная точка на экране, которую лисёнок может пойти «изучить».
 * [faceOutward] — у края экрана он смотрит наружу, будто выглядывает из телефона.
 */
data class PointOfInterest(
    val x: Float,
    val y: Float,
    val label: String,
    val comment: String? = null,
    val faceOutward: Boolean = false
)

/**
 * Откуда лисёнок узнаёт, что сейчас на экране.
 *
 * Сейчас — [HeuristicScreenAwareness]: типичные места любого экрана (часы и уведомления сверху,
 * центр, кнопки снизу, края, место последнего касания). Позже сюда подключается ИИ:
 * реализация через AccessibilityService (дерево элементов экрана) или снимок экрана + модель
 * будет отдавать настоящие элементы с подписями, а в [onStudied] — получать, что он «рассмотрел»,
 * чтобы прокомментировать или подсказать.
 */
interface ScreenAwareness {
    fun pointsOfInterest(screenW: Int, screenH: Int): List<PointOfInterest>
    fun onStudied(poi: PointOfInterest) {}
    /** Последнее известное место касания пользователя (лисёнку интересно, что там трогали). */
    fun rememberTouch(x: Float, y: Float) {}
}

class HeuristicScreenAwareness : ScreenAwareness {
    private var lastTouch: Pair<Float, Float>? = null

    override fun rememberTouch(x: Float, y: Float) { lastTouch = x to y }

    override fun pointsOfInterest(screenW: Int, screenH: Int): List<PointOfInterest> {
        val w = screenW.toFloat(); val h = screenH.toFloat()
        val list = mutableListOf(
            PointOfInterest(w * 0.5f, h * 0.10f, "часы и уведомления", "Что там пишут?"),
            PointOfInterest(w * rndF(0.25f, 0.75f), h * rndF(0.35f, 0.6f), "середина экрана", "Хм, интересно…"),
            PointOfInterest(w * 0.5f, h * 0.88f, "кнопки внизу", "А это что за кнопочки?"),
            PointOfInterest(w * 0.04f, h * rndF(0.3f, 0.8f), "левый край", "Что там, за краем?", faceOutward = true),
            PointOfInterest(w * 0.96f, h * rndF(0.3f, 0.8f), "правый край", "Кто-то там есть?", faceOutward = true)
        )
        lastTouch?.let { (x, y) -> list += PointOfInterest(x, y, "место, где ты трогал", "Ты здесь что-то нажимал?") }
        return list
    }
}
