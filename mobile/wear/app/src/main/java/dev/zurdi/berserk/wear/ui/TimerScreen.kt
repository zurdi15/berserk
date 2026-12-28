package dev.zurdi.berserk.wear.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import dev.zurdi.berserk.wear.R
import dev.zurdi.berserk.wear.TimerEngine
import dev.zurdi.berserk.wear.core.ActiveTimer
import dev.zurdi.berserk.wear.core.ExerciseSpec
import dev.zurdi.berserk.wear.core.PhoneClock
import dev.zurdi.berserk.wear.core.TimerFormat
import dev.zurdi.berserk.wear.core.TimerKind
import dev.zurdi.berserk.wear.notify.Haptics
import dev.zurdi.berserk.wear.sync.PhoneLink
import dev.zurdi.berserk.wear.ui.theme.Slab
import dev.zurdi.berserk.wear.update.AppUpdater
import dev.zurdi.berserk.wear.update.UpdateState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** últimos segundos: el anillo y los dígitos pasan a ámbar, el halo respira y hay tic háptico 3-2-1 */
private const val URGENT_MS = 10_000L

/** v0.35.1: OK y Cancelar, compactos y del mismo ancho */
private val ACTION_WIDTH = 104.dp

/** v0.38.0: tras "+ Serie"/"Terminar", los botones esperan al estado nuevo del móvil (o esto) */
private const val COMMAND_BUSY_MS = 3_000L

/** v0.38.0: cuánto se enseña "Abre berserk en el móvil" tras una orden sin web viva */
private const val UNDELIVERED_HINT_MS = 3_000L

/** v0.39.0: ancho del valor entre los botones de un stepper ("62.5 kg", "10 reps") */
private val STEPPER_VALUE_WIDTH = 84.dp


/**
 * Una sola pantalla con cuatro estados, por prioridad: alarma esperando el
 * OK (v0.29.0), temporizador en marcha (cuenta atrás en grande con su anillo
 * con halo, el crono del entreno pequeño debajo y cancelar), y reposo
 * (estado del enlace con el móvil). La fuente de verdad es el mismo tablero
 * persistido que pintan las notificaciones; la pantalla solo hace tic.
 * v0.38.0: con entreno en marcha y ejercicio actual publicado, el tiempo es la
 * primera página de un pager horizontal y la segunda es el ejercicio
 * ("+ Serie" / "Terminar", ver ExercisePage).
 */
@Composable
fun TimerApp(
    engine: TimerEngine,
    link: PhoneLink,
    updater: AppUpdater,
    appVersion: String,
    notificationsGranted: Boolean,
) {
    val board by engine.board.collectAsState()
    val exerciseSpec by engine.exercise.collectAsState()
    val undeliveredAt by engine.commandUndeliveredAt.collectAsState()
    val update by updater.state.collectAsState()
    val presenceFlow = remember(link) { link.phonePresence() }
    // arranca apagada hasta la primera lectura (sub-segundo): mejor que una runa optimista
    val phonePresence by presenceFlow.collectAsState(initial = PhoneLink.PhonePresence.NONE)
    var now by remember { mutableLongStateOf(PhoneClock.now()) }
    // v0.35.4 (zurdi: "que el anillo se vaya pintando progresivamente en vez de
    // a saltitos"): el reloj de la pantalla avanza por FOTOGRAMA mientras la
    // app está abierta (antes, cada 250 ms — 1,5° por tic en un descanso de
    // 60 s, que se notaba); el halo ya animaba así, el coste es el mismo
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { now = PhoneClock.now() }
        }
    }
    // v0.37.1: al abrir la app y al (re)aparecer el móvil, afinar el desfase de relojes
    LaunchedEffect(phonePresence) {
        if (phonePresence != PhoneLink.PhonePresence.NONE) engine.syncClock()
    }
    val scope = rememberCoroutineScope()

    val alarming = board.alarming()
    val primary = board.primary()

    AppScaffold {
        when {
            // v0.39.3 (zurdi: "cuando le das a ok al finalizar timer o cardio,
            // que se abra la app, que no se vuelva a la main face"): acusar y
            // punto. La v0.30.0 mataba además la Activity cuando la había
            // abierto el full-screen intent de la alarma, así que el OK
            // devolvía a la esfera; ahora se cae a la pantalla que toque —el
            // entreno en marcha, normalmente—, que es donde se sigue.
            alarming != null -> AlarmScreen(
                timer = alarming,
                onAcknowledge = { engine.acknowledge(alarming.kind) },
            )
            primary != null -> WorkoutScreens(
                timer = primary,
                workout = board.workout(),
                exercise = board.exerciseFor(exerciseSpec),
                now = now,
                undeliveredAt = undeliveredAt,
                onCancel = {
                    // optimista: se para aquí; si el móvil no está al alcance, su
                    // DataItem lo resucitará al reconectar mientras no haya vencido
                    engine.cancelLocally(primary.kind)
                    scope.launch { link.requestCancel(primary.kind) }
                },
                // sin móvil al alcance no hay ni acuse: se avisa como si lo hubiera devuelto
                onLogSet = { exercise, reps, load ->
                    scope.launch { if (!link.requestLogSet(exercise.weid, reps, load)) engine.onCommandUndelivered() }
                },
                onComplete = { exercise ->
                    scope.launch { if (!link.requestCompleteExercise(exercise.weid)) engine.onCommandUndelivered() }
                },
            )
            else -> IdleScreen(
                presence = phonePresence,
                notificationsGranted = notificationsGranted,
                appVersion = appVersion,
                update = update,
                onUpdate = updater::install,
            )
        }
    }
}

/**
 * v0.38.0 (zurdi: "añadir serie desde el reloj y poder finalizar ejercicio"):
 * sin ejercicio actual, la pantalla del tiempo a secas; con él, un pager —
 * página 0 el tiempo, página 1 el ejercicio. Una cuenta atrás NUEVA (la serie
 * se registró, desde aquí o desde el móvil, y arrancó el descanso) devuelve a
 * la página del tiempo: es lo que toca mirar.
 */
@Composable
private fun WorkoutScreens(
    timer: ActiveTimer,
    workout: ActiveTimer?,
    exercise: ExerciseSpec?,
    now: Long,
    undeliveredAt: Long,
    onCancel: () -> Unit,
    onLogSet: (ExerciseSpec, Int?, Double?) -> Unit,
    onComplete: (ExerciseSpec) -> Unit,
) {
    if (exercise == null) {
        RunningScreen(timer = timer, workout = workout, now = now, onCancel = onCancel)
        return
    }
    val pagerState = rememberPagerState(pageCount = { 2 })
    LaunchedEffect(timer.spec.sentAtEpochMs, timer.kind) {
        if (timer.kind.countsDown && pagerState.currentPage != 0) pagerState.animateScrollToPage(0)
    }
    HorizontalPagerScaffold(pagerState = pagerState) {
        HorizontalPager(state = pagerState) { page ->
            AnimatedPage(pageIndex = page, pagerState = pagerState) {
                if (page == 0) {
                    RunningScreen(timer = timer, workout = workout, now = now, onCancel = onCancel)
                } else {
                    ExercisePage(
                        exercise = exercise,
                        now = now,
                        undeliveredAt = undeliveredAt,
                        onLogSet = onLogSet,
                        onComplete = onComplete,
                    )
                }
            }
        }
    }
}

/**
 * v0.38.0: el ejercicio actual — nombre, series hechas/objetivo y la siguiente
 * serie, con "+ Serie" (solo si hay prefill: canLog) y "Terminar". Tras una
 * orden los botones esperan al estado nuevo del móvil (sentAt cambia) o unos
 * segundos; si el móvil devuelve que su web no estaba viva, se dice en vez de
 * quedarse mudo.
 * v0.39.0 (zurdi: "molaría poder cambiar los pesos/niveles y las reps desde
 * el reloj"): la siguiente serie va desglosada en dos steppers (reps y carga,
 * con el paso y los topes del formulario del móvil); "+ Serie" manda solo lo
 * que se tocó y cada publicación nueva del móvil (sentAt) los resetea a su
 * prefill. La columna hace scroll por si en esferas pequeñas no cabe todo.
 */
@Composable
private fun ExercisePage(
    exercise: ExerciseSpec,
    now: Long,
    undeliveredAt: Long,
    onLogSet: (ExerciseSpec, Int?, Double?) -> Unit,
    onComplete: (ExerciseSpec) -> Unit,
) {
    val aurora = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    var busyUntil by remember { mutableLongStateOf(0L) }
    var reps by remember(exercise.sentAtEpochMs) { mutableIntStateOf(exercise.reps) }
    var load by remember(exercise.sentAtEpochMs) { mutableDoubleStateOf(exercise.load) }
    var repsTouched by remember(exercise.sentAtEpochMs) { mutableStateOf(false) }
    var loadTouched by remember(exercise.sentAtEpochMs) { mutableStateOf(false) }
    LaunchedEffect(exercise.sentAtEpochMs, undeliveredAt) { busyUntil = 0L }
    val busy = now < busyUntil
    val phoneClosed = undeliveredAt > 0L && now - undeliveredAt in 0L..UNDELIVERED_HINT_MS
    val send: (() -> Unit) -> Unit = { action ->
        Haptics.tick(context)
        busyUntil = now + COMMAND_BUSY_MS
        action()
    }
    val loadLabel = if (exercise.loadMode == ExerciseSpec.LOAD_LEVEL) {
        stringResource(R.string.load_level, formatLoad(load))
    } else {
        "${formatLoad(load)} ${exercise.loadUnit}".trim()
    }

    ScreenScaffold { contentPadding ->
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Halo(color = aurora, alpha = 0.08f, radiusFraction = 0.8f)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = exercise.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = exercise.progressLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = aurora,
                    )
                    // sin steppers (prefill que no se desglosa) la siguiente serie va como etiqueta
                    if (!exercise.hasReps && !exercise.hasLoad && exercise.nextLabel.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = exercise.nextLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (exercise.hasReps) {
                    Spacer(Modifier.height(4.dp))
                    StepperRow(
                        value = stringResource(R.string.reps_value, reps),
                        canDec = reps > 1,
                        canInc = reps < 100,
                        onDec = { reps -= 1; repsTouched = true },
                        onInc = { reps += 1; repsTouched = true },
                    )
                }
                if (exercise.hasLoad) {
                    Spacer(Modifier.height(4.dp))
                    StepperRow(
                        value = loadLabel,
                        canDec = load - exercise.loadStep >= exercise.loadMin - 1e-9,
                        canInc = exercise.loadMax <= 0.0 || load + exercise.loadStep <= exercise.loadMax + 1e-9,
                        onDec = { load = roundLoad(load - exercise.loadStep); loadTouched = true },
                        onInc = { load = roundLoad(load + exercise.loadStep); loadTouched = true },
                    )
                }
                if (phoneClosed) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.phone_app_closed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(8.dp))
                CompactButton(
                    onClick = {
                        send { onLogSet(exercise, reps.takeIf { repsTouched }, load.takeIf { loadTouched }) }
                    },
                    enabled = exercise.canLog && !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = aurora,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.width(ACTION_WIDTH),
                ) {
                    Text(text = stringResource(R.string.exercise_add_set), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(6.dp))
                CompactButton(
                    onClick = { send { onComplete(exercise) } },
                    enabled = !busy,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Slab,
                        contentColor = aurora,
                    ),
                    modifier = Modifier.width(ACTION_WIDTH),
                ) {
                    Text(text = stringResource(R.string.exercise_finish), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** v0.39.0: [−] valor [+] — botones extra-pequeños (32 dp) para que quepan dos filas en la esfera */
@Composable
private fun StepperRow(value: String, canDec: Boolean, canInc: Boolean, onDec: () -> Unit, onInc: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(label = "−", enabled = canDec, onClick = onDec)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.width(STEPPER_VALUE_WIDTH),
        )
        StepButton(label = "+", enabled = canInc, onClick = onInc)
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(IconButtonDefaults.ExtraSmallButtonSize),
        colors = IconButtonDefaults.filledTonalIconButtonColors(),
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
    }
}

/** 62.5 → "62.5", 60.0 → "60" (la coma la pone el locale) */
private fun formatLoad(value: Double): String =
    if (value == Math.floor(value)) "%.0f".format(value) else "%.1f".format(value)

/** los pasos de 2.5 acumulan ruido binario: se redondea a centésimas */
private fun roundLoad(value: Double): Double = (value * 100).roundToInt() / 100.0

@Composable
private fun RunningScreen(timer: ActiveTimer, workout: ActiveTimer?, now: Long, onCancel: () -> Unit) {
    val countsDown = timer.kind.countsDown
    val remaining = timer.remainingMs(now)
    val urgent = countsDown && remaining <= URGENT_MS
    val accent = if (urgent) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    // el halo respira despacio en marcha y rápido en los últimos segundos
    val pulse by rememberPulse(periodMs = if (urgent) 500 else 2_400, label = "ring")
    val glow = if (urgent) pulse else 0.45f + 0.25f * pulse

    // tic háptico 3-2-1 solo mientras se mira la pantalla (la alarma de
    // verdad es la de AlarmService, con o sin pantalla)
    val context = LocalContext.current
    val secondsLeft = if (remaining <= 0L) 0L else (remaining + 999L) / 1000L
    LaunchedEffect(secondsLeft, countsDown) {
        if (countsDown && secondsLeft in 1L..3L) Haptics.tick(context)
    }

    ScreenScaffold { contentPadding ->
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (countsDown) {
                Halo(color = accent, alpha = if (urgent) 0.28f * pulse else 0.10f, radiusFraction = 0.9f)
                // v0.31.2 (zurdi: "no veo la cuenta atrás de la circunferencia
                // externa"): el anillo nítido es el indicador oficial de Material 3
                // —grueso y pegado al borde—; el halo propio va centrado en su
                // misma trayectoria (2dp de margen + media anchura de trazo)
                // v0.33.1: el arco es el tiempo TRANSCURRIDO (empieza vacío) sobre
                // una pista gris tenue — la fracción restante llenaba el anillo
                // casi entero desde el principio y se leía como fondo
                // v0.35.1: el anillo de la primera versión (pista tenue, halo y arco
                // fino), que se llena con el tiempo transcurrido
                GlowRing(progress = timer.elapsedFraction(now), color = accent, glow = glow)
            } else {
                Halo(color = MaterialTheme.colorScheme.primary, alpha = 0.08f + 0.05f * pulse, radiusFraction = 0.8f)
            }
            Column(
                modifier = Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = titleOf(timer),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                val scale = if (urgent) 1f + 0.05f * pulse else 1f
                Text(
                    text = if (countsDown) TimerFormat.countdown(remaining) else TimerFormat.elapsed(timer.elapsedMs(now)),
                    style = MaterialTheme.typography.numeralMedium,
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                )
                if (countsDown && workout != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.workout_elapsed, TimerFormat.elapsed(workout.elapsedMs(now))),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                if (countsDown) {
                    Spacer(Modifier.height(10.dp))
                    // v0.35.1: botón compacto, mismo ancho que el OK de la alarma;
                    // colores explícitos (el tonal por defecto de M3 salía lavanda)
                    CompactButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Slab,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.width(ACTION_WIDTH),
                    ) {
                        // v0.35.3: centrado explícito — el CompactButton reserva sitio para un icono
                        Text(text = stringResource(R.string.cancel), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/**
 * v0.29.0: alarma con halo al ritmo de la vibración y un OK que la para.
 * v0.35.0 (zurdi: "esos textos son innecesarios y tienen ruido; en la esfera
 * está todo un pelín apelotonado, el OK un pelín más pequeño"): sin título
 * ni ayuda — el halo ámbar y el nombre ya dicen qué pasa; OK al 46 % del ancho.
 */
@Composable
private fun AlarmScreen(timer: ActiveTimer, onAcknowledge: () -> Unit) {
    val ember = MaterialTheme.colorScheme.secondary
    // mismo periodo que el patrón de Haptics.ALARM (≈ 2 s por ciclo, ida y vuelta)
    val pulse by rememberPulse(periodMs = 1_000, label = "alarm")
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val entrance by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.82f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "entrance",
    )

    ScreenScaffold { contentPadding ->
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Halo(color = ember, alpha = 0.22f + 0.30f * pulse, radiusFraction = 1f)
            GlowRing(progress = 1f, color = ember, glow = pulse, startAngle = -90f, maxSweep = 360f, track = Color.Transparent)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = 26.dp)
                    .graphicsLayer {
                        scaleX = entrance
                        scaleY = entrance
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = titleOf(timer),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                CompactButton(
                    onClick = onAcknowledge,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ember,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    modifier = Modifier.width(ACTION_WIDTH),
                ) {
                    Text(text = stringResource(R.string.ok), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun IdleScreen(
    presence: PhoneLink.PhonePresence,
    notificationsGranted: Boolean,
    appVersion: String,
    update: UpdateState,
    onUpdate: () -> Unit,
) {
    val aurora = MaterialTheme.colorScheme.primary
    val pulse by rememberPulse(periodMs = 3_000, label = "idle")
    val nearby = presence == PhoneLink.PhonePresence.NEARBY
    val runeTint = when (presence) {
        PhoneLink.PhonePresence.NEARBY -> aurora
        PhoneLink.PhonePresence.REMOTE -> aurora.copy(alpha = 0.55f)
        PhoneLink.PhonePresence.NONE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    }
    val description = stringResource(
        when (presence) {
            PhoneLink.PhonePresence.NEARBY -> R.string.phone_connected
            PhoneLink.PhonePresence.REMOTE -> R.string.phone_remote
            PhoneLink.PhonePresence.NONE -> R.string.phone_disconnected
        },
    )
    ScreenScaffold { contentPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
            if (nearby) {
                Halo(color = aurora, alpha = 0.07f + 0.05f * pulse, radiusFraction = 0.7f)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    if (nearby) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .background(
                                    Brush.radialGradient(listOf(aurora.copy(alpha = 0.22f + 0.16f * pulse), Color.Transparent)),
                                    CircleShape,
                                ),
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_stat_berserk),
                        contentDescription = description,
                        tint = runeTint,
                        modifier = Modifier.size(44.dp),
                    )
                }
                if (!notificationsGranted) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.notifications_needed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
                UpdateAction(update, onUpdate)
            }
            Text(
                text = stringResource(R.string.version, appVersion),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            )
        }
    }
}

/**
 * Versión nueva: botón para instalarla y, desde ahí, en qué va. Solo en reposo:
 * instalar mata el proceso y en pleno entreno se llevaría la cuenta atrás.
 */
@Composable
private fun UpdateAction(update: UpdateState, onUpdate: () -> Unit) {
    val button = when (update) {
        is UpdateState.Available -> stringResource(R.string.update_available, update.version)
        is UpdateState.Failed -> stringResource(R.string.update_failed, update.version)
        else -> null
    }
    val progress = when (update) {
        is UpdateState.Downloading -> stringResource(R.string.update_downloading, update.percent)
        UpdateState.Asking -> stringResource(R.string.update_asking)
        UpdateState.Installing -> stringResource(R.string.update_installing)
        else -> null
    }
    if (button != null) {
        Spacer(Modifier.height(10.dp))
        CompactButton(
            onClick = onUpdate,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = Slab,
                contentColor = MaterialTheme.colorScheme.primary,
            ),
        ) {
            Text(text = button, textAlign = TextAlign.Center, maxLines = 1)
        }
    } else if (progress != null) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = progress,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
    }
}

// v0.36.1 (zurdi: "en el title deja solo el nombre del ejercicio"): el móvil
// manda "Descanso · Press banca" / "Cardio · Correr" (así lo lee la
// notificación, que no tiene más contexto), pero en la esfera el anillo y el
// número ya dicen qué es — se queda solo lo que va tras el último separador.
// Lo mismo con la línea del crono del entreno bajo la cuenta atrás: sin
// "Entrenando ·", solo el tiempo (strings.xml).
private const val TITLE_SEPARATOR = " · "

internal fun displayTitle(title: String): String {
    val idx = title.lastIndexOf(TITLE_SEPARATOR)
    if (idx < 0) return title
    return title.substring(idx + TITLE_SEPARATOR.length).trim().ifEmpty { title }
}

@Composable
private fun titleOf(timer: ActiveTimer): String = displayTitle(timer.spec.title).ifEmpty {
    stringResource(
        when (timer.kind) {
            TimerKind.REST -> R.string.kind_rest
            TimerKind.CARDIO -> R.string.kind_cardio
            TimerKind.WORKOUT -> R.string.kind_workout
        },
    )
}
