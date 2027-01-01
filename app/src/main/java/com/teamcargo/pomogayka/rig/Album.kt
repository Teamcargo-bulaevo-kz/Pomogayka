package com.teamcargo.pomogayka.rig

/** Наклейка альбома: [hint] — как её открыть. */
enum class Sticker(val icon: String, val title: String, val hint: String) {
    PET("💛", "Мурлыка", "погладь его"),
    SWING("🎠", "Качели", "возьми на руки и тихонько покачай"),
    FLY("🚀", "Лётчик", "возьми на руки и брось"),
    WALL("🏓", "Отскок", "брось так, чтобы отскочил от края экрана"),
    SHELF("🪺", "Точная посадка", "брось так, чтобы приземлился на окно, кнопку или карточку"),
    BALL("🧶", "Клубок", "дай ему клубок"),
    CLIMB("🧗", "Скалолаз", "отправь полазить или дождись, пока полезет сам"),
    JOKER("🤪", "Шутник", "посмотри пять разных приколов"),
    HELPER("⌨️", "Помощник", "печатай или читай, пока не придёт посмотреть"),
    MOVIE("🍿", "Кино вместе", "посмотрите вместе видео"),
    FEED("🥣", "Сытый", "включи «Забота» и покорми"),
    BATH("🛁", "Чистюля", "включи «Забота» и искупай: потри, пока не станет чистым"),
    HIDE("🙈", "Сыщик", "включи «Игры» и найди его в прятках"),
    FETCH("🎾", "Неси мячик!", "включи «Игры» и попроси принести"),
    TAG("🐾", "Салки", "включи второго зверька и дождись, пока начнут играть"),
    SLEEP("🌙", "Сладкий сон", "положи в корзинку или уложи спать")
}

/** Альбом открытий: что вы с питомцем уже делали. Хранится только в настройках на устройстве. */
class Album(private val store: Store) {
    /** Открылась новая наклейка. */
    var onNew: (Sticker) -> Unit = {}
    private fun set(key: String) = (store.text(key) ?: "").split(',').filter { it != "" }.toMutableSet()
    private val got by lazy { set("album") }
    fun has(s: Sticker) = s.name in got
    val count get() = Sticker.entries.count { has(it) }
    fun add(s: Sticker) { if (!got.add(s.name)) return; store.put("album", got.joinToString(",")); onNew(s) }
    fun gag(name: String) {
        if (has(Sticker.JOKER)) return
        val seen = set("album_gags"); if (!seen.add(name)) return
        store.put("album_gags", seen.joinToString(",")); if (seen.size >= 5) add(Sticker.JOKER)
    }
    /** Пришёл посмотреть, чем ты занят. */
    fun company(mode: String) { if (mode == "video") add(Sticker.MOVIE) else if (mode == "type" || mode == "read") add(Sticker.HELPER) }
    /** Долетел: отскакивал ли от края и на полоску ли встал. */
    fun landed(bounces: Int, shelf: Boolean) { add(Sticker.FLY); if (bounces > 0) add(Sticker.WALL); if (shelf) add(Sticker.SHELF) }
}
