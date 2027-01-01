package com.teamcargo.pomogayka.rig

/** Куда записываются настройки и память: на телефоне — настройки приложения, на компьютере — настройки пользователя. */
interface Store {
    fun text(key: String): String?
    fun put(key: String, value: String)
}

/** Дополнения. Все выключены, пока их не включат переключателем в приложении. */
enum class Feature(val key: String, val title: String, val about: String) {
    SOUND("f_sound", "Звуки", "Мурчит, тявкает, гавкает, топает и сопит во сне — тихонько. Молчит, когда идёт видео, музыка или звонок."),
    MEMORY("f_memory", "Характер и память", "Запоминает, где его гладят и в какие часы ты приходишь. Скучает, радуется, обижается, если его трясти, — и прощает, когда погладишь."),
    GROWTH("f_growth", "Растёт", "Станет малышом и за две недели подрастёт до взрослого."),
    CARE("f_care", "Забота", "Можно покормить, искупать и уложить. Иногда попросит сам. Если забыть — ничего плохого не случится."),
    GAMES("f_games", "Игры", "Прятки, «принеси мячик» и «поймай хвост»."),
    OUTFIT("f_outfit", "Наряды", "Шарфик, шапка, очки. На праздники — свои."),
    FRIEND("f_friend", "Второй зверёк", "Играют, дразнят друг друга и спят рядышком."),
    REMIND("f_remind", "Напоминания", "Приносит записку в зубах: попить воды, пора спать, таймер на уроки, перерыв."),
    DEVICE("f_device", "Чувствует телефон", "Замечает зарядку, севшую батарею, ночь и перемену погоды.")
}

/** Повадки, которые есть у него сразу. Любую можно выключить. */
enum class Habit(val key: String, val title: String, val about: String) {
    COMPANY("h_company", "Подходит посмотреть", "Печатаешь, листаешь, читаешь или смотришь видео — подойдёт, посмотрит, посидит рядом и пойдёт дальше."),
    FINGER("h_finger", "Бегает за пальцем", "Иногда мчится туда, где ты трогаешь экран, и балуется лапкой."),
    CLIMB("h_climb", "Лазает по экрану", "От скуки забирается на стенки и прыгает по кнопкам и карточкам."),
    TOSS("h_toss", "Можно бросать", "Возьми на руки и отпусти на взмахе — полетит, отскочит от края и встанет на лапы."),
    TALK("h_talk", "Говорит", "Иногда над ним появляется облачко со словами.")
}

/** Праздники со своим нарядом. */
enum class Holiday(val title: String, val head: String, val eyes: String, val neck: String) {
    NEW_YEAR("Новый год", "santa", "", "scarf"), LOVE("День влюблённых", "", "hearts", "bow"), SPRING("8 Марта", "flower", "", "bow"),
    NAURYZ("Наурыз", "takiya", "", ""), KIDS("День защиты детей", "propeller", "", ""), SCHOOL("1 сентября", "", "glasses", "bow");
    companion object {
        fun of(month: Int, day: Int): Holiday? = when (month * 100 + day) {
            in 1220..1231, in 101..114 -> NEW_YEAR; in 213..214 -> LOVE; in 306..309 -> SPRING; in 320..323 -> NAURYZ; in 531..601 -> KIDS; in 831..902 -> SCHOOL; else -> null
        }
    }
}

/** Что надето: на голове, на глазах, на шее. */
data class Outfit(val head: String = "", val eyes: String = "", val neck: String = "") {
    companion object {
        val HEAD = listOf("" to "ничего", "cap" to "вязаная шапка", "propeller" to "кепка с пропеллером", "crown" to "корона", "flower" to "цветок", "takiya" to "тюбетейка", "santa" to "новогодняя")
        val EYES = listOf("" to "ничего", "glasses" to "очки", "dark" to "тёмные очки", "hearts" to "сердечки")
        val NECK = listOf("scarf" to "шарфик", "bow" to "бантик", "" to "ничего")
    }
}

/** Настройки дополнений. Читаются каждый раз заново, поэтому переключатель действует сразу. */
class Options(val store: Store) {
    fun on(f: Feature) = store.text(f.key) == "1"
    fun set(f: Feature, v: Boolean) = store.put(f.key, if (v) "1" else "0")

    fun on(h: Habit) = store.text(h.key) != "0"
    fun set(h: Habit, v: Boolean) = store.put(h.key, if (v) "1" else "0")

    private fun pick(key: String, list: List<Pair<String, String>>) = store.text(key)?.takeIf { v -> list.any { it.first == v } } ?: list[0].first
    var head: String get() = pick("o_head", Outfit.HEAD); set(v) = store.put("o_head", v)
    var eyes: String get() = pick("o_eyes", Outfit.EYES); set(v) = store.put("o_eyes", v)
    var neck: String get() = pick("o_neck", Outfit.NECK); set(v) = store.put("o_neck", v)
    /** По праздникам переодевается сам. */
    var holidays: Boolean get() = store.text("o_holiday") != "0"; set(v) = store.put("o_holiday", if (v) "1" else "0")
    fun outfit(month: Int, day: Int, hour: Int): Outfit {
        val night = on(Feature.DEVICE) && (hour >= 22 || hour < 7)
        if (!on(Feature.OUTFIT)) return Outfit(head = if (night) "nightcap" else "")
        val h = if (holidays) Holiday.of(month, day) else null
        if (h != null) return Outfit(h.head.ifEmpty { head }, h.eyes.ifEmpty { eyes }, h.neck.ifEmpty { neck })
        return Outfit(head.ifEmpty { if (night) "nightcap" else "" }, eyes, neck)
    }

    /** Как зовут; пусто — ещё не назвали. */
    var name: String get() = store.text("pet_name") ?: ""; set(v) = store.put("pet_name", v.replace(Regex("\\s+"), " ").trim().take(16).trim())
    /** Во сколько раз больше обычного. */
    var size: String get() = store.text("pet_size")?.takeIf { v -> SIZES.any { it.first == v } } ?: "m"; set(v) = store.put("pet_size", v)
    val scale: Float get() = when (size) { "s" -> 0.75f; "l" -> 1.35f; else -> 1f }

    /** Кто второй. По умолчанию — не такой, как первый. */
    fun friend(pet: String): String = store.text("friend_pet")?.takeIf { it in PETS } ?: if (pet == "cat") "dog" else "cat"
    fun setFriend(id: String) = store.put("friend_pet", id)

    /** Через сколько минут напомнить о воде (0 — не надо) и во сколько пора спать («21:30» или пусто). */
    var water: Int get() = store.text("r_water")?.toIntOrNull() ?: 60; set(v) = store.put("r_water", v.toString())
    var bed: String get() = store.text("r_bed") ?: "21:30"; set(v) = store.put("r_bed", v)
    /** Таймер на уроки: сколько минут и когда закончится (0 — не идёт). */
    var lesson: Int get() = store.text("r_lesson")?.toIntOrNull() ?: 25; set(v) = store.put("r_lesson", v.toString())
    var lessonEnd: Long get() = store.text("r_lesson_end")?.toLongOrNull() ?: 0L; set(v) = store.put("r_lesson_end", v.toString())

    companion object {
        val SIZES = listOf("s" to "маленький", "m" to "обычный", "l" to "большой")
        val PETS = listOf("fox", "cat", "dog")
        val WATER = listOf(30, 45, 60, 90, 120, 0)
        val BED = listOf("20:00", "20:30", "21:00", "21:30", "22:00", "22:30", "23:00", "")
        val LESSON = listOf(15, 20, 25, 30, 40, 45, 60)
    }
}
