package com.example.budgetsim

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/* =====================================================================
 *  ЭКОНОМИЧЕСКИЙ СИМУЛЯТОР ЛИЧНОГО БЮДЖЕТА
 *  Этап 1: доход, расходы, жильё, питание, обучение, накопления
 *  Этап 2: случайные события, кредиты, цели, уровни, статистика, достижения
 *  Этап 3: ИИ-модуль (анализ решений, рекомендации, прогноз,
 *          адаптация событий, оценка стратегии) — работает офлайн
 *
 *  Использование: создайте проект "Empty Activity" (Jetpack Compose),
 *  package com.example.budgetsim, и замените MainActivity.kt этим файлом.
 * ===================================================================== */

// ------------------------------------------------------------------
// МОДЕЛИ ДАННЫХ
// ------------------------------------------------------------------

fun Long.money(): String {
    val s = abs(this).toString().reversed().chunked(3).joinToString(" ").reversed()
    return (if (this < 0) "-" else "") + s + " ₸"
}

data class Option(val name: String, val cost: Long, val desc: String, val gain: Double = 0.0)

val housingOptions = listOf(
    Option("Общежитие", 20_000, "Дёшево, но мало комфорта"),
    Option("Аренда комнаты", 55_000, "Баланс цены и комфорта"),
    Option("Аренда квартиры", 100_000, "Максимум комфорта, высокая цена")
)
val foodOptions = listOf(
    Option("Экономное питание", 35_000, "Готовка дома, акции"),
    Option("Обычное питание", 55_000, "Дом + иногда кафе"),
    Option("Рестораны и доставка", 100_000, "Вкусно, но дорого")
)
val eduOptions = listOf(
    Option("Без обучения", 0, "Нет затрат, нет роста навыка", 0.0),
    Option("Онлайн-курсы", 15_000, "Навык +0.5 в месяц", 0.5),
    Option("Университет / магистратура", 40_000, "Навык +1.2 в месяц", 1.2)
)

val studentHousingOptions = listOf(
    Option("Своя квартира", 0, "Собственное жильё, нет расходов на аренду."),
    Option("Общежитие", 20_000, "Дёшево, но мало комфорта."),
    Option("Аренда комнаты", 55_000, "Больше личного пространства, умеренная стоимость.")
)
val studentFoodOptions = listOf(
    foodOptions[0].copy(cost = 25_000),
    foodOptions[1],
    foodOptions[2].copy(cost = 80_000)
)

enum class Level(
    val title: String, val desc: String,
    val incomeMult: Double, val costMult: Double,
    val months: Int, val startCash: Long
) {
    STUDENT("Уровень 1: Студент", "12 месяцев. Малый доход, простые расходы.", 1.0, 1.0, 12, 50_000),
    SPECIALIST("Уровень 2: Молодой человек (без семьи)", "18 месяцев. Выше доход и цены.", 2.0, 1.8, 18, 150_000),
    FAMILY("Уровень 3: Семейная жизнь", "24 месяца. Большой доход, большие траты и риски.", 3.5, 3.0, 24, 300_000)
}

data class Loan(val name: String, val balance: Long, val monthlyPrincipal: Long, val rate: Double)

data class Event(
    val title: String, val text: String, val good: Boolean, val tag: String,
    val base: Long = 0, val byIncome: Double = 0.0
) {
    fun amount(g: Game): Long =
        if (byIncome != 0.0) (g.income() * byIncome).toLong()
        else (base * g.level.costMult).toLong()
}

val allEvents = listOf(
    Event("Сломался телефон", "Пришлось купить новый.", false, "tech", -40_000),
    Event("Визит к врачу", "Неожиданные медицинские расходы.", false, "health", -45_000),
    Event("Простуда", "Лекарства и больничный.", false, "health", -20_000),
    Event("Штраф", "Штраф за нарушение.", false, "life", -15_000),
    Event("Поломка техники", "Ремонт бытовой техники.", false, "tech", -50_000),
    Event("Рост цен", "Продукты подорожали.", false, "life", -20_000),
    Event("Потеря кошелька", "Часть наличных потеряна.", false, "life", -30_000),
    Event("Задержка зарплаты", "Часть дохода не поступила.", false, "work", 0, byIncome = -0.4),
    Event("Подработка", "Разовый заказ принёс деньги.", true, "work", 60_000),
    Event("Премия", "Работа отмечена бонусом.", true, "work", 0, byIncome = 0.5),
    Event("Подарок от родных", "Приятный сюрприз.", true, "life", 40_000),
    Event("Продажа ненужных вещей", "Освободили место и деньги.", true, "life", 20_000),
    Event("Кэшбэк", "Вернулась часть покупок.", true, "finance", 15_000),
    Event("Скидки", "Удачно закупились.", true, "finance", 10_000)
)

data class MonthRecord(
    val month: Int, val income: Long, val expenses: Long, val saved: Long,
    val netWorth: Long, val eventTitle: String?, val eventAmount: Long
)

data class MonthReport(
    val month: Int, val income: Long, val expenses: Long, val loanPay: Long,
    val saved: Long, val interest: Long, val event: Event?, val eventAmount: Long,
    val notes: List<String>, val ai: List<String>
)

data class Goal(
    val id: String, val title: String, val desc: String,
    val check: (Game) -> Boolean, val progress: (Game) -> Float
)

data class Achievement(val id: String, val title: String, val desc: String, val check: (Game) -> Boolean)

val achievements = listOf(
    Achievement("first", "Первый шаг", "Пройти первый месяц") { it.history.size >= 1 },
    Achievement("saver", "Накопитель", "Накопления больше 2 месячных доходов") { it.savings >= it.income() * 2 },
    Achievement("cushion", "Финансовая подушка", "Выполнить цель «Подушка безопасности»") { "cushion" in it.doneGoals },
    Achievement("debtfree", "Без долгов", "6 месяцев подряд без кредитов") { it.noDebtStreak >= 6 },
    Achievement("investor", "Инвестор в себя", "Довести навык до 3") { it.skill >= 3.0 },
    Achievement("discipline", "Дисциплина", "6 месяцев подряд откладывать 20%+") { it.highSaveStreak >= 6 },
    Achievement("survivor", "Выживальщик", "Пережить 5 случайных событий") { it.eventsCount >= 5 },
    Achievement("borrower", "Первый кредит", "Взять кредит (с умом!)") { it.loansTaken >= 1 },
    Achievement("million", "Миллионер", "Чистый капитал от 1 000 000 ₸") { it.netWorth() >= 1_000_000 },
    Achievement("master", "Мастер стратегии", "Закончить игру с оценкой ИИ 70+") { it.finished && Advisor.score(it).total >= 70 }
)

// ------------------------------------------------------------------
// ИГРОВАЯ ЛОГИКА
// ------------------------------------------------------------------

class Game(val level: Level) {
    var studentIncome by mutableLongStateOf(150_000L)
    val availableHousing = if (level == Level.STUDENT) studentHousingOptions else housingOptions
    val availableFood = if (level == Level.STUDENT) studentFoodOptions else foodOptions
    val availableEdu = if (level == Level.STUDENT) eduOptions.take(2) else eduOptions
    var month by mutableIntStateOf(1)
    var cash by mutableLongStateOf(level.startCash)
    var savings by mutableLongStateOf(0L)
    var skill by mutableDoubleStateOf(0.0)
    var housing by mutableIntStateOf(0)
    var food by mutableIntStateOf(1)
    var edu by mutableIntStateOf(0)
    var savePercent by mutableIntStateOf(10)
    var finished by mutableStateOf(false)

    val loans = mutableStateListOf<Loan>()
    val history = mutableStateListOf<MonthRecord>()
    val unlocked = mutableStateListOf<String>()
    val doneGoals = mutableStateListOf<String>()

    var noDebtStreak = 0
    var highSaveStreak = 0
    var eventsCount = 0
    var loansTaken = 0

    private val target = (150_000 * level.incomeMult * 4).toLong()

    val goals = listOf(
        Goal("cushion", "Подушка безопасности", "Накопить 3 месячных расхода",
            { it.savings >= 3 * it.fixedExpenses() },
            { (it.savings.toFloat() / (3 * it.fixedExpenses()).coerceAtLeast(1)).coerceIn(0f, 1f) }),
        Goal("big", "Крупная цель", "Накопить ${target.money()}",
            { it.savings >= target },
            { (it.savings.toFloat() / target).coerceIn(0f, 1f) }),
        Goal("nodebt", "Жизнь без долгов", "Закрыть все кредиты (после 3-го месяца)",
            { it.loans.isEmpty() && it.month > 3 },
            { if (it.loans.isEmpty()) 1f else (1f - it.debtTotal().toFloat() / (it.income() * 3)).coerceIn(0f, 0.9f) }),
        Goal("skill", "Прокачка навыков", "Довести навык до 3",
            { it.skill >= 3.0 }, { (it.skill / 3.0).toFloat().coerceIn(0f, 1f) })
    )

    fun income(): Long = if (level == Level.STUDENT) studentIncome else (150_000 * level.incomeMult * (1 + 0.05 * skill.toInt())).toLong()
    fun housingCost() = (availableHousing[housing].cost * level.costMult).toLong()
    fun foodCost() = (availableFood[food].cost * level.costMult).toLong()
    fun eduCost() = (availableEdu[edu].cost * level.costMult).toLong()
    fun fixedExpenses() = housingCost() + foodCost() + eduCost()
    fun loanPayments() = loans.sumOf { (it.balance * it.rate).toLong() + min(it.balance, it.monthlyPrincipal) }
    fun debtTotal() = loans.sumOf { it.balance }
    fun netWorth() = cash + savings - debtTotal()
    fun monthlyFree() = income() - fixedExpenses() - loanPayments()

    fun takeLoan(amount: Long, term: Int) {
        loans.add(Loan("Кредит на $term мес.", amount, amount / term, 0.015))
        cash += amount
        loansTaken++
    }

    fun repay(i: Int) {
        val l = loans[i]
        if (cash >= l.balance) {
            cash -= l.balance
            loans.removeAt(i)
        }
    }

    fun nextMonth(): MonthReport {
        val notes = mutableListOf<String>()
        val inc = income()
        val exp = fixedExpenses()

        // платежи по кредитам
        var loanPay = 0L
        for (i in loans.indices) {
            val l = loans[i]
            val interest = (l.balance * l.rate).toLong()
            val pr = min(l.balance, l.monthlyPrincipal)
            loanPay += interest + pr
            loans[i] = l.copy(balance = l.balance - pr)
        }
        loans.removeAll { it.balance <= 0 }

        cash += inc - exp - loanPay
        skill += availableEdu[edu].gain

        // автонакопление
        val want = inc * savePercent / 100
        val transfer = max(0L, min(want, cash))
        cash -= transfer
        savings += transfer
        val interestSav = (savings * 0.005).toLong()
        savings += interestSav

        // случайное событие (с адаптацией от ИИ)
        var ev: Event? = null
        var evAmount = 0L
        if (Random.nextDouble() < 0.6) {
            ev = Advisor.pickEvent(this)
            evAmount = ev.amount(this)
            cash += evAmount
            eventsCount++
        }

        // покрытие дефицита
        if (cash < 0) {
            val fromSav = min(savings, -cash)
            savings -= fromSav
            cash += fromSav
            if (fromSav > 0) notes.add("Дефицит покрыт из накоплений: ${fromSav.money()}")
        }
        if (cash < 0) {
            val d = -cash
            loans.add(Loan("Срочный займ (4%/мес.)", d, d / 3, 0.04))
            cash = 0
            loansTaken++
            notes.add("Денег не хватило: оформлен срочный займ ${d.money()} под 4% в месяц!")
        }

        history.add(
            MonthRecord(month, inc, exp + loanPay, transfer, netWorth(), ev?.title, evAmount)
        )

        noDebtStreak = if (loans.isEmpty()) noDebtStreak + 1 else 0
        highSaveStreak = if (savePercent >= 20) highSaveStreak + 1 else 0

        month++
        if (month > level.months) finished = true
        checkProgress(notes)

        val report = MonthReport(
            month - 1, inc, exp, loanPay, transfer, interestSav, ev, evAmount, notes,
            Advisor.analyze(this).take(3)
        )
        return report
    }

    private fun checkProgress(notes: MutableList<String>) {
        goals.forEach { g ->
            if (g.id !in doneGoals && g.check(this)) {
                doneGoals.add(g.id)
                notes.add("🎯 Цель выполнена: ${g.title}")
            }
        }
        achievements.forEach { a ->
            if (a.id !in unlocked && a.check(this)) {
                unlocked.add(a.id)
                notes.add("🏆 Достижение: ${a.title}")
            }
        }
    }
}

// ------------------------------------------------------------------
// ИИ-МОДУЛЬ (этап 3) — локальная экспертная система
// ------------------------------------------------------------------

data class Forecast(val horizon: Int, val low: Long, val mid: Long, val high: Long, val deficitRisk: Int)
data class Score(val total: Int, val parts: List<Pair<String, Int>>, val grade: String)

object Advisor {

    fun emergencyMonths(g: Game): Double =
        g.savings.toDouble() / g.fixedExpenses().coerceAtLeast(1)

    /** Адаптация игровых событий под состояние игрока. */
    fun pickEvent(g: Game): Event {
        val em = emergencyMonths(g)
        val weights = allEvents.map { e ->
            var w = 1.0
            if (!e.good) {
                if (em < 1) w *= 0.6                         // игроку тяжело — смягчаем
                else if (em >= 3 && g.loans.isEmpty()) w *= 1.4 // игрок силён — усложняем
            } else if (em < 1) w *= 1.3
            if (e.tag == "health" && g.food == 0) w *= 2.0   // плохое питание → здоровье
            if (e.tag == "work" && e.good && g.skill >= 3) w *= 1.8 // навык → премии
            w
        }
        var r = Random.nextDouble() * weights.sum()
        for (i in allEvents.indices) {
            r -= weights[i]
            if (r <= 0) return allEvents[i]
        }
        return allEvents.last()
    }

    /** Анализ последнего месяца. */
    fun analyze(g: Game): List<String> {
        val last = g.history.lastOrNull() ?: return listOf("Пока нет данных для анализа.")
        val out = mutableListOf<String>()
        val rate = if (last.income > 0) last.saved * 100 / last.income else 0
        when {
            rate >= 20 -> out.add("Отличная норма сбережений: $rate% дохода.")
            rate >= 10 -> out.add("Нормальный уровень накоплений ($rate%). Цель — 15–20%.")
            else -> out.add("Вы откладываете лишь $rate% дохода. Попробуйте поднять до 15–20%.")
        }
        val ratio = last.expenses.toDouble() / last.income.coerceAtLeast(1)
        if (ratio > 0.8) out.add("Расходы и платежи съедают ${(ratio * 100).toInt()}% дохода — слишком много.")
        val housingShare = g.housingCost().toDouble() / g.income()
        if (housingShare > 0.4) out.add("Жильё занимает ${(housingShare * 100).toInt()}% дохода (норма до 30–35%).")
        if (last.eventAmount < 0) {
            if (emergencyMonths(g) >= 1) out.add("Событие «${last.eventTitle}» не ударило сильно: помогла финансовая подушка.")
            else out.add("Событие «${last.eventTitle}» больно ударило по бюджету: подушки не хватило.")
        }
        if (g.debtTotal() > g.income() * 3) out.add("Долг превышает 3 месячных дохода — риск долговой ямы.")
        return out
    }

    /** Персональные рекомендации. */
    fun recommendations(g: Game): List<String> {
        val out = mutableListOf<String>()
        val em = emergencyMonths(g)
        if (em < 1) out.add("Создайте подушку безопасности: сначала накопите 1 месячный расход, затем 3.")
        if (g.loans.any { it.rate >= 0.04 }) out.add("Срочно закройте займ под 4% в месяц — это самый дорогой долг.")
        else if (g.loans.isNotEmpty() && g.cash > g.debtTotal() + g.fixedExpenses()) out.add("Свободных денег хватает — погасите кредит досрочно и экономьте на процентах.")
        if (g.savePercent < 15) out.add("Увеличьте автонакопление до 15–20%.")
        if (g.edu == 0 && g.monthlyFree() > g.income() * 0.3) out.add(if (g.level == Level.STUDENT) "Есть запас в бюджете: курсы помогут развить навык." else "Есть запас в бюджете: курсы повысят навык и доход (+5% за каждый уровень навыка).")
        if (g.edu > 0 && g.monthlyFree() < 0) out.add("Обучение сейчас не по карману: бюджет в минусе.")
        if (g.foodCost() > g.income() * 0.3) out.add("Питание занимает слишком большую долю дохода — переходите на более экономный вариант.")
        if (g.housingCost() > g.income() * 0.4) out.add("Рассмотрите более дешёвое жильё — оно сейчас главный источник давления на бюджет.")
        if (g.monthlyFree() < 0) out.add("Ежемесячный баланс отрицательный! Сократите расходы немедленно.")
        if (out.isEmpty()) out.add("Стратегия сбалансирована. Продолжайте — и держите подушку на уровне 3+ месяцев.")
        return out
    }

    /** Мгновенная оценка решения о кредите. */
    fun loanAdvice(g: Game, amount: Long, term: Int): String {
        val payment = amount / term + (amount * 0.015).toLong()
        val after = (g.fixedExpenses() + g.loanPayments() + payment).toDouble() / g.income()
        return buildString {
            append("Платёж: ~${payment.money()} в месяц. Нагрузка на бюджет: ${(after * 100).toInt()}% дохода.\n")
            append("Переплата: ~${(payment * term - amount).money()}.\n\n")
            append(
                when {
                    after > 0.9 -> "ИИ: очень рискованно. Любое событие приведёт к дефициту."
                    after > 0.7 -> "ИИ: умеренный риск. Убедитесь, что есть подушка безопасности."
                    else -> "ИИ: нагрузка приемлема, если деньги идут на полезную цель (обучение, ремонт)."
                }
            )
        }
    }

    /** Прогноз на несколько месяцев методом Монте-Карло. */
    fun forecast(g: Game, horizon: Int = 6): Forecast {
        val n = 300
        val res = LongArray(n)
        var deficits = 0
        val net = g.income() - g.fixedExpenses() - g.loanPayments()
        val debt0 = g.loans.sumOf { max(0L, it.balance - it.monthlyPrincipal * horizon) }
        repeat(n) { i ->
            var cash = g.cash
            var sav = g.savings
            var hit = false
            var extraDebt = 0L
            repeat(horizon) {
                cash += net
                val t = max(0L, min(g.income() * g.savePercent / 100, cash))
                cash -= t
                sav += t
                sav += (sav * 0.005).toLong()
                if (Random.nextDouble() < 0.6) cash += allEvents.random().amount(g)
                if (cash < 0) {
                    val f = min(sav, -cash)
                    sav -= f
                    cash += f
                    if (cash < 0) { hit = true; extraDebt += -cash; cash = 0 }
                }
            }
            if (hit) deficits++
            res[i] = cash + sav - debt0 - extraDebt
        }
        res.sort()
        return Forecast(horizon, res[n / 10], res[n / 2], res[n * 9 / 10], deficits * 100 / n)
    }

    /** Оценка финансовой стратегии 0–100. */
    fun score(g: Game): Score {
        val inc = g.income().toDouble()
        val s1 = (min(1.0, emergencyMonths(g) / 3.0) * 30).toInt()
        val s2 = (25 * (1 - min(1.0, g.debtTotal() / (inc * 6)))).toInt()
        val ratio = (g.fixedExpenses() + g.loanPayments()) / inc
        val s3 = (20 * (1 - ((ratio - 0.6) / 0.4).coerceIn(0.0, 1.0))).toInt()
        val s4 = (min(1.0, g.skill / 3.0) * 15).toInt()
        val comfort = (g.housing + g.food) / 4.0
        val s5 = when { comfort < 0.25 -> 4; comfort <= 0.75 -> 10; else -> 6 }
        val total = s1 + s2 + s3 + s4 + s5
        val grade = when {
            total >= 85 -> "A — финансовый гуру"
            total >= 70 -> "B — уверенная стратегия"
            total >= 50 -> "C — есть над чем работать"
            total >= 30 -> "D — рискованная стратегия"
            else -> "E — нужен пересмотр решений"
        }
        return Score(
            total,
            listOf(
                "Подушка безопасности (до 30)" to s1, "Долговая нагрузка (до 25)" to s2,
                "Баланс бюджета (до 20)" to s3, "Развитие навыков (до 15)" to s4,
                "Качество жизни (до 10)" to s5
            ), grade
        )
    }
}

// ------------------------------------------------------------------
// UI
// ------------------------------------------------------------------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@Composable
fun App() {
    var game by remember { mutableStateOf<Game?>(null) }
    val g = game
    if (g == null) StartScreen { game = Game(it) }
    else GameScreen(g) { game = null }
}

@Composable
fun StartScreen(onStart: (Level) -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("💰 Симулятор личного бюджета", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Управляйте доходом, жильём, питанием, обучением и накоплениями. " +
            "Справляйтесь с событиями, берите кредиты с умом и получайте советы ИИ.")
        Level.values().forEach { lvl ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(lvl.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(lvl.desc)
                    if (lvl == Level.STUDENT) Text("Доход: 80 000–200 000 ₸/мес. (на выбор)")
                    else Text("Доход: ${(150_000 * lvl.incomeMult).toLong().money()}/мес.")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { onStart(lvl) }) { Text("Начать") }
                }
            }
        }
    }
}

@Composable
fun GameScreen(g: Game, onRestart: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<MonthReport?>(null) }
    val titles = listOf("Бюджет", "Цели", "Статистика", "Достижения", "ИИ-советник")

    if (g.finished && report == null) {
        FinalScreen(g, onRestart)
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "${g.level.title} • месяц ${min(g.month, g.level.months)}/${g.level.months}",
            Modifier.padding(12.dp), fontWeight = FontWeight.Bold
        )
        ScrollableTabRow(selectedTabIndex = tab) {
            titles.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
            when (tab) {
                0 -> BudgetTab(g)
                1 -> GoalsTab(g)
                2 -> StatsTab(g)
                3 -> AchievementsTab(g)
                else -> AiTab(g)
            }
        }
        Button(
            onClick = { report = g.nextMonth() },
            Modifier.fillMaxWidth().padding(8.dp).navigationBarsPadding()
        ) { Text("Следующий месяц ▶") }
    }

    report?.let { r ->
        AlertDialog(
            onDismissRequest = { report = null },
            confirmButton = { TextButton({ report = null }) { Text("OK") } },
            title = { Text("Итоги месяца ${r.month}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Доход: ${r.income.money()}")
                    Text("Расходы: ${r.expenses.money()}")
                    if (r.loanPay > 0) Text("Платежи по кредитам: ${r.loanPay.money()}")
                    Text("Отложено: ${r.saved.money()} (+${r.interest.money()} процентов)")
                    r.event?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            (if (it.good) "🟢 " else "🔴 ") + it.title + ": " + r.eventAmount.money(),
                            fontWeight = FontWeight.Bold
                        )
                        Text(it.text)
                    }
                    r.notes.forEach { Text("• $it") }
                    Spacer(Modifier.height(8.dp))
                    Text("🤖 Анализ ИИ:", fontWeight = FontWeight.Bold)
                    r.ai.forEach { Text("• $it") }
                }
            }
        )
    }
}

@Composable
fun BudgetTab(g: Game) {
    var pending by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var refused by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Наличные: ${g.cash.money()}")
            Text("Накопления: ${g.savings.money()}")
            Text("Долги: ${g.debtTotal().money()}")
            Text("Чистый капитал: ${g.netWorth().money()}", fontWeight = FontWeight.Bold)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Доход: ${g.income().money()}/мес. (навык ${"%.1f".format(g.skill)})")
            Text("Расходы: ${g.fixedExpenses().money()} + платежи ${g.loanPayments().money()}")
            Text("Свободный остаток: ${g.monthlyFree().money()}", fontWeight = FontWeight.Bold)
        }
    }
    if (g.level == Level.STUDENT) {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("💰 Доход: ${g.studentIncome.money()}/мес.", fontWeight = FontWeight.Bold)
                Slider(
                    value = (g.studentIncome / 10_000).toFloat(),
                    onValueChange = { g.studentIncome = kotlin.math.round(it).toLong() * 10_000L },
                    valueRange = 8f..20f, steps = 11
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("80 000 ₸", fontSize = 12.sp)
                    Text("200 000 ₸", fontSize = 12.sp)
                }
            }
        }
    }
    OptionPicker("🏠 Жильё", g.availableHousing, g.housing, g.level.costMult) { g.housing = it }
    OptionPicker("🍽 Питание", g.availableFood, g.food, g.level.costMult) { g.food = it }
    OptionPicker("🎓 Обучение", g.availableEdu, g.edu, g.level.costMult) { g.edu = it }

    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("💼 Накопления: ${g.savePercent}% дохода", fontWeight = FontWeight.Bold)
            Slider(
                value = g.savePercent.toFloat(), onValueChange = { g.savePercent = it.toInt() },
                valueRange = 0f..50f, steps = 9
            )
            Text("Накопления приносят 0.5% в месяц.", fontSize = 12.sp)
        }
    }

    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("🏦 Кредиты (1.5% в месяц)", fontWeight = FontWeight.Bold)
            g.loans.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.name)
                        Text("Остаток: ${l.balance.money()}", fontSize = 12.sp)
                    }
                    TextButton(onClick = { g.repay(i) }, enabled = g.cash >= l.balance) { Text("Погасить") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ pending = g.income() to 6 }) { Text("1 доход / 6 мес.") }
                OutlinedButton({ pending = g.income() * 3 to 12 }) { Text("3 дохода / 12 мес.") }
            }
        }
    }

    pending?.let { (amount, term) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Взять кредит ${amount.money()}?") },
            text = { Text(Advisor.loanAdvice(g, amount, term)) },
            confirmButton = {
                TextButton({
                    if (g.debtTotal() + amount > g.income() * 6) refused = true
                    else g.takeLoan(amount, term)
                    pending = null
                }) { Text("Взять") }
            },
            dismissButton = { TextButton({ pending = null }) { Text("Отмена") } }
        )
    }
    if (refused) {
        AlertDialog(
            onDismissRequest = { refused = false },
            confirmButton = { TextButton({ refused = false }) { Text("OK") } },
            title = { Text("Отказ банка") },
            text = { Text("Общий долг не может превышать 6 месячных доходов.") }
        )
    }
}

@Composable
fun OptionPicker(title: String, options: List<Option>, selected: Int, mult: Double, onSelect: (Int) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            options.forEachIndexed { i, o ->
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(i) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected == i, { onSelect(i) })
                    Column {
                        Text("${o.name} — ${(o.cost * mult).toLong().money()}")
                        Text(o.desc, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun GoalsTab(g: Game) {
    g.goals.forEach { goal ->
        val done = goal.id in g.doneGoals
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text((if (done) "✅ " else "🎯 ") + goal.title, fontWeight = FontWeight.Bold)
                Text(goal.desc)
                Spacer(Modifier.height(6.dp))
                val p = if (done) 1f else goal.progress(g)
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Text("${(p * 100).toInt()}%", fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun StatsTab(g: Game) {
    if (g.history.isEmpty()) {
        Text("Статистика появится после первого месяца.")
        return
    }
    val h = g.history
    Text("Динамика чистого капитала", fontWeight = FontWeight.Bold)
    LineChart(h.map { it.netWorth })
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Всего заработано: ${h.sumOf { it.income }.money()}")
            Text("Всего потрачено: ${h.sumOf { it.expenses }.money()}")
            Text("Всего отложено: ${h.sumOf { it.saved }.money()}")
            Text("Средняя норма накоплений: ${h.sumOf { it.saved } * 100 / h.sumOf { it.income }.coerceAtLeast(1)}%")
            Text("Событий пережито: ${g.eventsCount}")
            Text("Кредитов взято: ${g.loansTaken}")
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("По месяцам", fontWeight = FontWeight.Bold)
    h.reversed().forEach {
        Text("М${it.month}: капитал ${it.netWorth.money()}" +
            (it.eventTitle?.let { t -> " • $t (${it.eventAmount.money()})" } ?: ""), fontSize = 13.sp)
    }
}

@Composable
fun LineChart(values: List<Long>) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        if (values.size < 2) return@Canvas
        val mn = values.min()
        val mx = values.max()
        val range = (mx - mn).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = size.height - (v - mn).toFloat() / range * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 6f))
    }
}

@Composable
fun AchievementsTab(g: Game) {
    achievements.forEach { a ->
        val ok = a.id in g.unlocked
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text((if (ok) "🏆 " else "🔒 ") + a.title, fontWeight = FontWeight.Bold)
                Text(a.desc, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun AiTab(g: Game) {
    val sc = remember(g.month, g.cash, g.savings, g.housing, g.food, g.edu, g.savePercent, g.loans.size) {
        Advisor.score(g)
    }
    val fc = remember(g.month, g.cash, g.savings, g.housing, g.food, g.edu, g.savePercent, g.loans.size) {
        Advisor.forecast(g)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("📊 Оценка стратегии: ${sc.total}/100", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(sc.grade)
            sc.parts.forEach { Text("• ${it.first}: ${it.second}", fontSize = 13.sp) }
        }
    }
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("🔮 Прогноз на ${fc.horizon} мес. (при текущих настройках)", fontWeight = FontWeight.Bold)
            Text("Пессимистично: ${fc.low.money()}")
            Text("Вероятно: ${fc.mid.money()}")
            Text("Оптимистично: ${fc.high.money()}")
            Text("Риск дефицита бюджета: ${fc.deficitRisk}%")
        }
    }
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("💡 Персональные рекомендации", fontWeight = FontWeight.Bold)
            Advisor.recommendations(g).forEach { Text("• $it") }
        }
    }
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("🧠 Анализ последнего месяца", fontWeight = FontWeight.Bold)
            Advisor.analyze(g).forEach { Text("• $it") }
            Spacer(Modifier.height(6.dp))
            Text(
                "События адаптируются: при слабой подушке риск неприятностей снижается, " +
                    "при сильной финансовой позиции — растёт; плохое питание повышает шанс болезней.",
                fontSize = 12.sp
            )
        }
    }
}

@Composable
fun FinalScreen(g: Game, onRestart: () -> Unit) {
    val sc = Advisor.score(g)
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("🏁 Игра окончена!", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Чистый капитал: ${g.netWorth().money()}", fontSize = 18.sp)
        Text("Оценка ИИ: ${sc.total}/100 — ${sc.grade}", fontWeight = FontWeight.Bold)
        sc.parts.forEach { Text("• ${it.first}: ${it.second}") }
        Text("Цели: ${g.doneGoals.size}/${g.goals.size}")
        Text("Достижения: ${g.unlocked.size}/${achievements.size}")
        Spacer(Modifier.height(8.dp))
        Text("Рекомендации на будущее:", fontWeight = FontWeight.Bold)
        Advisor.recommendations(g).forEach { Text("• $it") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRestart) { Text("Играть снова") }
    }
}
