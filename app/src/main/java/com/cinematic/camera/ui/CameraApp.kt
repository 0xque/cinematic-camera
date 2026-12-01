package com.cinematic.camera.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinematic.camera.capture.CameraEngine
import com.cinematic.camera.capture.CaptureState
import com.cinematic.camera.capture.Pipeline
import com.cinematic.camera.capture.VideoProfile
import com.cinematic.camera.capture.Take
import com.cinematic.camera.color.Cube
import com.cinematic.camera.color.AutoLookSelector
import com.cinematic.camera.color.AdaptiveColor
import com.cinematic.camera.color.SceneAutoLook
import com.cinematic.camera.color.Grade
import com.cinematic.camera.color.Look
import com.cinematic.camera.color.LookStorage
import com.cinematic.camera.color.SavedLook
import com.cinematic.camera.color.originalLooks
import com.cinematic.camera.media.PhotoReviewState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.log10

private val Context.preferences by preferencesDataStore("instrument")
private val audioKey = booleanPreferencesKey("audio")
private val liteKey = booleanPreferencesKey("lite_preview")
private val favoriteKey = stringSetPreferencesKey("favorites")
private val leftKey = booleanPreferencesKey("left_handed")
private val hudKey = stringSetPreferencesKey("hidden_hud")
private val horizonKey = booleanPreferencesKey("horizon")
internal enum class Drawer(val label: String) {
    OUTPUT("Output"), EXPOSURE("Exposure"), FOCUS("Focus"), WB("White balance"),
    LENS("Lens"), AUDIO("Audio"), TOOLS("Pro controls"), LOOKS("Looks & presets"),
    MEDIA("Media library"), VIDEO_REVIEW("Media library"), PHOTO_REVIEW("Photo Auto Look"), COLORIST("Auto Look & colorist"), PRODUCTION("Production & motion"), REMOTE("Paired camera remote"), SETTINGS("Settings & diagnostics"), MONITOR("Guides & monitoring")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraApp(engine: CameraEngine) {
    val context = LocalContext.current
    var hasCamera by remember { mutableStateOf(context.granted(Manifest.permission.CAMERA)) }
    val cameraState by engine.state.collectAsStateWithLifecycle()
    val state = if (hasCamera) cameraState else cameraState.copy(ready = false)
    val photoReview by engine.photoReview.state.collectAsStateWithLifecycle()
    val remoteState by engine.remote.state.collectAsStateWithLifecycle()
    val prefs by context.preferences.data.collectAsStateWithLifecycle(initialValue = null)
    val left = prefs?.get(leftKey) ?: false
    val hiddenHud = prefs?.get(hudKey).orEmpty()
    val horizon = prefs?.get(horizonKey) ?: false
    val scope = rememberCoroutineScope()
    val audioEnabled = prefs?.get(audioKey) ?: true
    val liteEnabled = prefs?.get(liteKey) ?: false
    LaunchedEffect(audioEnabled) { engine.setAudio(audioEnabled) }
    LaunchedEffect(liteEnabled) { engine.setLite(liteEnabled) }
    fun setAudio(enabled: Boolean) {
        engine.setAudio(enabled)
        scope.launch { context.preferences.edit { it[audioKey] = enabled } }
    }
    val storage = remember { LookStorage(context) }
    var drawer by rememberSaveable { mutableStateOf<Drawer?>(null) }

    var guide by rememberSaveable { mutableStateOf("Off") }
    var instrument by rememberSaveable { mutableStateOf(ScopeMode.OFF) }
    var zebraLevel by rememberSaveable { mutableIntStateOf(95) }
    var edgeSensitivity by rememberSaveable { mutableIntStateOf(50) }
    var largeScope by rememberSaveable { mutableStateOf(false) }
    var clearPreview by rememberSaveable { mutableStateOf(false) }
    var showCompare by rememberSaveable { mutableStateOf(false) }
    var lab by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.photoMode) {
        if (!state.photoMode && drawer == Drawer.PHOTO_REVIEW) drawer = null
    }
    val library = drawer == Drawer.LOOKS || drawer == Drawer.MEDIA || drawer == Drawer.VIDEO_REVIEW
    var hasRecentVideo by remember { mutableStateOf(false) }
    LaunchedEffect(state.photoMode, state.clipRevision, library) {
        if (!state.photoMode && !library) {
            hasRecentVideo = withContext(Dispatchers.IO) { engine.clips.list().latestCapturedVideo() != null }
        }
    }
    BackHandler(library || lab) { if (library) drawer = null else lab = false }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasCamera = context.granted(Manifest.permission.CAMERA) }
    LaunchedEffect(library, hasCamera, state.active) { engine.pausePreview(library || !hasCamera) }
    LaunchedEffect(instrument, lab, clearPreview, library) { engine.scopes(instrument != ScopeMode.OFF && !lab && !clearPreview && !library) }
    LaunchedEffect(instrument, lab, clearPreview, library, zebraLevel, edgeSensitivity) {
        val mode = if (lab || clearPreview || library) 0 else when (instrument) {
            ScopeMode.ZEBRA -> 1
            ScopeMode.PEAKING -> 2
            ScopeMode.FALSE_COLOR -> 3
            else -> 0
        }
        engine.monitoringOverlay(mode, zebraLevel/100f, edgeSensitivity/100f)
    }
    var compare by remember { mutableStateOf(false) }
    var split by rememberSaveable { mutableStateOf(true) }
    var grade by remember { mutableStateOf(Grade()) }
    var photoGrade by remember { mutableStateOf(Grade()) }
    var autoLook by rememberSaveable { mutableStateOf(false) }
    var autoReason by remember { mutableStateOf<String?>(null) }
    val autoPicker = remember { AutoLookSelector() }
    var adaptiveLook by rememberSaveable { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var referenceSource by remember { mutableStateOf<ByteArray?>(null) }
    val autoPixels by engine.scopeSamples.collectAsStateWithLifecycle()
    LaunchedEffect(autoLook, lab, library, state.active, drawer) {
        engine.autoLookSampling((autoLook || drawer == Drawer.COLORIST) && !lab && !library && !state.active)
    }
    LaunchedEffect(lab) {
        if (lab && autoLook) {
            autoLook = false
            autoReason = null
            autoPicker.reset()
        }
    }
    var saved by remember { mutableStateOf<List<SavedLook>>(emptyList()) }
    val favoriteNames = prefs?.get(favoriteKey).orEmpty()
    var history by remember { mutableStateOf(listOf<Grade>()) }
    var undone by remember { mutableStateOf(listOf<Grade>()) }
    var saveAs by remember { mutableStateOf<Boolean?>(null) }
    var saveName by remember { mutableStateOf("") }
    var currentSaved by remember { mutableStateOf<SavedLook?>(null) }
    var exportText by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it
    }
    var pendingPermissionForPhoto by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val recordPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val requestedPhoto = pendingPermissionForPhoto
        pendingPermissionForPhoto = null
        if (requestedPhoto != null && engine.state.value.photoMode == requestedPhoto) {
            when {
                result[Manifest.permission.WRITE_EXTERNAL_STORAGE] == false -> engine.tell("Storage permission is required to save.")
                result[Manifest.permission.RECORD_AUDIO] == false -> engine.tell("Allow microphone access or turn audio off in Settings.")
                result.isNotEmpty() && result.values.all { it } -> engine.start(if (requestedPhoto) photoGrade else grade)
            }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val content = exportText
            scope.launch {
                runCatching { withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(content) }
                } }.onSuccess { engine.tell("File exported.") }
                    .onFailure { engine.tell("Export failed. ${it.localizedMessage.orEmpty()}") }
            }
        }
    }
    fun exportFile(name: String, content: String) {
        exportText = content
        export.launch(name)
    }
    fun edit(value: Grade, checkpoint: Boolean = true) {
        if (state.active) return
        if (engine.state.value.profile.hdr) { engine.tell("Select SDR in Output before editing looks."); return }
        if (checkpoint && grade != value) {
            history = (history.takeLast(39) + grade)
            undone = emptyList()
        }
        grade = value
        if (state.pipeline == Pipeline.DIRECT && value != Grade()) engine.configure(pipeline = Pipeline.CLEAN)
    }
    fun openLab() {
        if (state.active) return
        if (state.profile.hdr) { engine.tell("Select SDR to open Look Lab."); drawer = Drawer.OUTPUT; return }
        if (state.photoMode) engine.photoMode(false)
        drawer = null
        if (engine.state.value.pipeline == Pipeline.DIRECT) engine.configure(pipeline = Pipeline.CLEAN)
        lab = true
    }
    fun openColorist() {
        if (state.active) return
        if (state.profile.hdr) { engine.tell("Select SDR in Output before using the colorist."); drawer = Drawer.OUTPUT; return }
        if (state.photoMode) engine.photoMode(false)
        if (engine.state.value.pipeline == Pipeline.DIRECT) engine.configure(pipeline = Pipeline.CLEAN)
        lab = false
        drawer = Drawer.COLORIST
    }
    fun applyGenerated(look: Look) {
        if (engine.state.value.active) return
        autoLook = false
        autoReason = null
        autoPicker.reset()
        currentSaved = null
        edit(Grade(look = look, strength = 1f))
        engine.tell("Generated ${look.name}. Save or export the cube to reuse it.")
    }
    fun generateScene() {
        val pixels = autoPixels?.copyOf() ?: return
        val choice = SceneAutoLook.recommend(pixels) ?: return
        generating = true
        scope.launch {
            try {
                val look = withContext(Dispatchers.Default) { AdaptiveColor.scene(pixels, choice) }
                if (look != null) applyGenerated(look) else engine.tell("Could not generate a look from this scene.")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                engine.tell("Scene LUT generation failed.")
            } finally { generating = false }
        }
    }
    val referencePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val source = referenceSource
        referenceSource = null
        if (uri != null && source != null) {
            generating = true
            scope.launch {
                try {
                    val target = withContext(Dispatchers.IO) { referencePixels(context, uri) }
                    val look = withContext(Dispatchers.Default) { AdaptiveColor.reference(source, target) }
                    if (look != null) applyGenerated(look)
                    else engine.tell("Reference matching needs usable source and reference contrast.")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    engine.tell("Could not read or match the reference image.")
                } finally { generating = false }
            }
        }
    }
    fun toggleAutoLook() {
        if (state.active || state.photoMode) return
        if (state.profile.hdr) { engine.tell("Auto Look requires SDR."); drawer = Drawer.OUTPUT; return }
        autoLook = !autoLook
        autoReason = if (autoLook) "Analyzing scene color and light…" else null
        autoPicker.reset()
        if (autoLook && state.pipeline == Pipeline.DIRECT) engine.configure(pipeline = Pipeline.CLEAN)
    }
    fun choose(value: Look) {
        if (state.profile.hdr) { engine.tell("Select SDR before applying a look."); drawer = Drawer.OUTPUT; return }
        if (state.photoMode) engine.photoMode(false)
        autoLook = false
        autoReason = null
        currentSaved = null
        if (value in originalLooks) edit(Grade(look = value))
        else edit(grade.copy(look = value))
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Imported"
                    val reader = checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader()
                    reader.use {
                        if (name.endsWith(".json", true)) {
                            val buffer = CharArray(8192)
                            val raw = StringBuilder()
                            while (true) {
                                val count = it.read(buffer)
                                if (count < 0) break
                                require(raw.length + count <= 5_500_000) { "Preset exceeds the import limit." }
                                raw.append(buffer, 0, count)
                            }
                            val decoded = storage.decode("", raw.toString())
                            storage.save(decoded.name, decoded.grade, decoded.capture)
                        } else {
                            val title = name.substringBeforeLast('.').trim().take(64).ifEmpty { "Imported cube" }
                            storage.save(title, Grade(look = Look(title, "Imported", Cube.parse(it))), null)
                        }
                    }
                } }.onSuccess {
                    saved = listOf(it) + saved
                    autoLook = false
                    currentSaved = it
                    edit(it.grade)
                    engine.tell("Imported ${it.name}.")
                }.onFailure { engine.tell("Import failed. ${it.localizedMessage.orEmpty()}") }
                importing = false
            }
        }
    }
    LaunchedEffect(Unit) { saved = withContext(Dispatchers.IO) { storage.all() } }
    LaunchedEffect(grade, compare, split, lab, state.busy) { engine.render(grade, compare, split && lab) }
    LaunchedEffect(autoPixels, autoLook, state.active, state.pipeline, lab, library, adaptiveLook) {
        if (!autoLook || state.active || lab || library || state.pipeline == Pipeline.DIRECT) return@LaunchedEffect
        val pixels = autoPixels ?: return@LaunchedEffect
        if (pixels.isEmpty()) {
            autoReason = "Scene analysis unavailable on this camera"
            return@LaunchedEffect
        }
        val recommendation = autoPicker.consider(pixels, SystemClock.elapsedRealtime()) ?: return@LaunchedEffect
        val selected = originalLooks.firstOrNull { it.name == recommendation.name } ?: return@LaunchedEffect
        val generated = if (adaptiveLook) withContext(Dispatchers.Default) { AdaptiveColor.scene(pixels, recommendation) } else null
        val next = generated?.let { Grade(look = it) } ?: Grade(look = selected, strength = recommendation.strength)
        if (grade != next) {
            grade = next
            currentSaved = null
        }
        autoReason = recommendation.reason
    }
    val orientation = LocalConfiguration.current.orientation
    val view = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    LaunchedEffect(orientation, state.busy) {
        view.post { view.display?.rotation?.let(engine::orientation) }
    }
    fun selectCaptureMode(photo: Boolean) {
        if (state.active || state.photoMode == photo) return
        autoLook = false
        autoReason = null
        autoPicker.reset()
        compare = false
        lab = false
        engine.photoMode(photo)
    }
    fun record() {
        if (state.busy == Take.RECORDING) {
            engine.stop()
            return
        }
        if (!context.granted(Manifest.permission.CAMERA)) {
            hasCamera = false
            if (state.photoMode) engine.photoReview.clear()
            return
        }
        val permissions = buildList {
            if (!state.photoMode && state.audio && !context.granted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT < 29 && !context.granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (permissions.isEmpty()) engine.start(if (state.photoMode) photoGrade else grade)
        else {
            if (state.photoMode) engine.photoReview.clear()
            pendingPermissionForPhoto = state.photoMode
            recordPermissions.launch(permissions.toTypedArray())
        }
    }
    fun applySaved(item: SavedLook) {
        if (state.profile.hdr) { engine.tell("Select SDR before applying a video look preset."); drawer = Drawer.OUTPUT; return }
        if (state.photoMode) engine.photoMode(false)
        autoLook = false
        autoReason = null
        val configuration = item.capture
        val skipped = mutableListOf<String>()
        if (configuration != null) {
            val format = state.formats.firstOrNull { it.label == configuration.optString("resolution") }
            val fps = configuration.optInt("fps").takeIf { it > 0 }
            val bitrate = configuration.optInt("bitrate").takeIf { it in 4..32 }
            val pipeline = Pipeline.entries.firstOrNull { it.name == configuration.optString("pipeline") }
            val wantedStabilization = configuration.optBoolean("stabilization")
            val supportedFps = fps?.takeIf { it in (format ?: state.format)?.rates.orEmpty() }
            if (format == null) skipped.add("resolution")
            if (fps != null && supportedFps == null) skipped.add("frame rate")
            if (bitrate == null) skipped.add("bitrate")
            if (pipeline == null) skipped.add("output mode")
            if (wantedStabilization && !state.controls.eis) skipped.add("stabilization")
            engine.configure(format ?: state.format, supportedFps, bitrate ?: state.bitrate,
                pipeline ?: state.pipeline, wantedStabilization && state.controls.eis)
            setAudio(configuration.optBoolean("audio", true))
            guide = configuration.optString("guide", guide).takeIf { it in guides } ?: guide
            if (grade != item.grade) {
                history = history.takeLast(39) + grade
                undone = emptyList()
                grade = item.grade
            }
        } else edit(item.grade)
        currentSaved = item
        drawer = null
        if (skipped.isNotEmpty()) engine.tell("Preset adapted. Skipped ${skipped.joinToString()}.")
    }

    fun quickPreset(choice: StoryPreset) {
        if (state.profile.hdr) { engine.tell("Select SDR before applying a video look preset."); drawer = Drawer.OUTPUT; return }
        if (state.photoMode) engine.photoMode(false)
        autoLook = false
        autoReason = null
        val format = state.formats.firstOrNull { it.label == "1080p" }
            ?: state.formats.firstOrNull { it.label == "720p" } ?: state.format
        val rate = choice.fps?.takeIf { it in format?.rates.orEmpty() }
        val look = originalLooks.first { it.name == choice.look }
        engine.configure(format = format, fps = rate, pipeline = if (look.cube == null) Pipeline.DIRECT else Pipeline.CLEAN)
        grade = Grade(look = look)
        currentSaved = null
        guide = choice.guide
        drawer = null
        if (choice.fps != null && rate == null) engine.tell("${choice.name} requested ${choice.fps} fps. This lens and resolution use Auto.")
    }

    var recentMessage by remember(state.message) { mutableStateOf(state.message) }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(6_000)
            recentMessage = null
        }
    }
    val recording = state.busy == Take.RECORDING
    val notice = state.warning ?: when {
        state.active && state.audioIssue -> "Microphone reported an error."
        recording && state.audioMuted -> "Microphone muted."
        recording && state.audioInputChanged -> "Audio input changed."
        hasCamera && !state.active && state.recovering -> "Checking interrupted recordings…"
        hasCamera && !state.active && !state.ready -> state.message ?: "Starting camera…"
        state.photoMode && photoReview == PhotoReviewState.Unavailable -> "Photo preview unavailable. Check the saved JPEG in your gallery."
        else -> recentMessage
    }
    val live = remember {
        movableContentOf<Modifier, String, Boolean, () -> Unit> { modifier, frame, available, permission ->
            Viewfinder(engine, view, modifier, frame, available, permission)
        }
    }
    val reviewKey: @Composable () -> Unit = {
        if (state.photoMode && !state.active) {
            PhotoReviewKey(photoReview) { drawer = Drawer.PHOTO_REVIEW }
        } else if (!state.photoMode && !state.active && hasRecentVideo) {
            IconKey(ToolIcon.LIBRARY, "Review last video") { drawer = Drawer.VIDEO_REVIEW }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val landscape = maxWidth > maxHeight && maxWidth >= 420.dp
        val liveContent: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.background(Color.Black)) {
                live(Modifier.fillMaxSize(), if (clearPreview && !lab) "Off" else guide, hasCamera) {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
                if (lab && split && hasCamera && !state.gpuFailed) {
                    Box(Modifier.align(Alignment.Center).fillMaxHeight().width(1.dp).background(Paper.copy(alpha = .68f)))
                    Hint("Before", Paper, Modifier.align(Alignment.BottomStart).padding(10.dp).background(Chrome).padding(5.dp))
                    Hint("After", Paper, Modifier.align(Alignment.BottomEnd).padding(10.dp).background(Chrome).padding(5.dp))
                }
                if (horizon && !lab && !clearPreview) HorizonOverlay(Modifier.align(Alignment.Center).size(140.dp, 48.dp))
                if (!lab && !clearPreview && instrument != ScopeMode.OFF && state.pipeline != Pipeline.DIRECT) {
                    ScopeOverlay(engine, instrument, Modifier.align(Alignment.TopEnd).padding(8.dp), zebraLevel, edgeSensitivity, largeScope)
                }
                if (showCompare && !clearPreview && !lab && state.pipeline != Pipeline.DIRECT && hasCamera && !state.active) {
                    CompareKey(compare, Modifier.align(Alignment.BottomEnd).padding(8.dp)) { compare = it }
                }
                if (hasCamera) Column(Modifier.align(Alignment.TopCenter).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (recording) Text("REC ${state.timecode}", Modifier.background(Ink, InstrumentShape).padding(8.dp),
                        color = Record, style = Timecode)
                    notice?.let {
                        Hint(it, Amber, Modifier.background(Ink, InstrumentShape).padding(horizontal = 8.dp, vertical = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (remoteState.role != "Off" && !lab) {
                        Hint("Bluetooth ${remoteState.role} · ${remoteState.peer}", Paper,
                            Modifier.background(Ink, InstrumentShape).padding(4.dp))
                    }
                    if (!state.active && !lab && notice == null) {
                        val captureSetting = when {
                            state.photoMode && state.rawPhoto -> "RAW"
                            state.photoMode && state.bracketSpacing > 0f -> "Bracketed photo"
                            !state.photoMode && state.pipeline == Pipeline.BAKED -> "Baked look"
                            !state.photoMode && state.pipeline == Pipeline.CLEAN -> "Preview look · clean video"
                            else -> null
                        }
                        captureSetting?.let { Hint(it, Amber, Modifier.background(Ink, InstrumentShape).padding(4.dp)) }
                    }
                }
            }
        }
        if (library) {
            val panel = checkNotNull(drawer)
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconKey(ToolIcon.BACK, "Back to camera") { drawer = null }
                    Text(panel.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                }
                LibraryBody(panel, Modifier.weight(1f), engine, state.clipRevision, ::exportFile) {
                    LooksPanel(originalLooks, saved, favoriteNames, importing,
                        choose = { choose(it); drawer = null }, apply = ::applySaved,
                        favorite = { name -> scope.launch { context.preferences.edit { settings ->
                            val existing = settings[favoriteKey].orEmpty()
                            settings[favoriteKey] = if (name in existing) existing - name else existing + name
                        } } },
                        import = { import.launch(arrayOf("*/*")) }, quick = ::quickPreset,
                        save = { preset -> saveName = if (preset) "" else currentSaved?.name.orEmpty(); saveAs = preset },
                        export = { item -> exportFile("${item.name}.json", storage.encode(item)) })
                }
                LibraryNav(panel, onCamera = { drawer = null; lab = false }, onLab = ::openLab,
                    onLooks = { drawer = Drawer.LOOKS }, onMedia = { drawer = Drawer.MEDIA })
            }
        } else if (lab) {
            val panelWidth = minOf(maxWidth * .46f, 340.dp)
            val labControls: @Composable () -> Unit = {
                LookLab(grade, split, history.isNotEmpty(), undone.isNotEmpty(), state.lite,
                    change = { value, checkpoint -> edit(value, checkpoint) }, onSplit = { split = !split },
                    undo = { undone = undone + grade; grade = history.last(); history = history.dropLast(1) },
                    redo = { history = history + grade; grade = undone.last(); undone = undone.dropLast(1) },
                    save = { saveName = currentSaved?.name.orEmpty(); saveAs = false }, looks = { drawer = Drawer.LOOKS })
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconKey(ToolIcon.BACK, "Back to camera") { lab = false }
                    Text("Look Lab", style = MaterialTheme.typography.titleLarge)
                }
                if (landscape) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        liveContent(Modifier.weight(1f).fillMaxHeight().clip(InstrumentShape))
                        Box(Modifier.widthIn(max = panelWidth).fillMaxHeight()) { labControls() }
                    }
                } else {
                    liveContent(Modifier.weight(1f).fillMaxWidth().clip(CardShape))
                    Box(Modifier.weight(.9f).fillMaxWidth()) { labControls() }
                }
            }
        } else {
            val dock: @Composable () -> Unit = {
                CaptureDock(state, landscape, hasCamera, ::selectCaptureMode, ::record, engine::flip,
                    onPro = { drawer = Drawer.TOOLS }, review = reviewKey)
            }
            if (landscape) {
                Row(Modifier.fillMaxSize()) {
                    if (left) dock()
                    liveContent(Modifier.weight(1f).fillMaxHeight())
                    if (!left) dock()
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    liveContent(Modifier.weight(1f).fillMaxWidth())
                    dock()
                }
            }
        }
    }

    val deviceReport = { diagnostics(state) }
    drawer?.takeUnless { library }?.let { panel ->
        ModalBottomSheet(onDismissRequest = { drawer = null }, containerColor = Raised,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .72f).dp)
                .padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (panel != Drawer.TOOLS && panel != Drawer.PHOTO_REVIEW) {
                        IconKey(ToolIcon.BACK, "Back to Pro") { drawer = Drawer.TOOLS }
                    }
                    Text(panel.label, Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    Key("Close") { drawer = null }
                }
                key(panel) {
                    Column(Modifier.weight(1f, fill = false).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (panel != Drawer.PHOTO_REVIEW) state.message?.let { Hint(it, Amber) }
                        when (panel) {
                            Drawer.PHOTO_REVIEW -> PhotoReviewPanel(photoReview) {
                                engine.photoReview.clear()
                                drawer = null
                            }
                            Drawer.OUTPUT -> OutputPanel(state, engine, photoGrade) { photoGrade = it }
                            Drawer.EXPOSURE -> ExposurePanel(state, engine, ::openLab)
                            Drawer.FOCUS -> FocusPanel(state, engine)
                            Drawer.WB -> WhiteBalancePanel(state, engine, ::openLab)
                            Drawer.LENS -> LensPanel(state, engine)
                            Drawer.AUDIO -> AudioPanel(state, engine, ::setAudio)
                            Drawer.TOOLS -> ProControls(state, remoteState.role != "Off", open = {
                                if (it == Drawer.COLORIST) openColorist() else drawer = it
                            }, openLab = ::openLab)
                            Drawer.MONITOR -> {
                                MonitorPanel(guide, { guide = it }, state, instrument, { instrument = it })
                                Section("Viewfinder layout")
                                ToggleRow("Clear viewfinder", clearPreview) {
                                    clearPreview = it
                                    if (it) compare = false
                                }
                                Hint("Hides guides, scopes, the horizon level and the A/B button.")
                                ToggleRow("Large scope", largeScope) { largeScope = it }
                                ToggleRow("Horizon level", horizon) { value ->
                                    scope.launch { context.preferences.edit { it[horizonKey] = value } }
                                }
                                Hint("Zebras, focus edges and false color draw only on preview-only GPU surfaces, never on encoder outputs. Small maps remain available as a fallback.")
                                if (!state.photoMode && state.pipeline != Pipeline.DIRECT) {
                                    ToggleRow("Show preview A/B button", showCompare, enabled = !clearPreview) {
                                        showCompare = it
                                        if (!it) compare = false
                                    }
                                }
                                CaptureReadouts(state, grade.look.name, hiddenHud)
                                Section("Readout visibility")
                                listOf("RES","FPS","CODEC","LUT","LENS","STAB","ISO","SHUTTER","WB","FOCUS","EV").forEach { item ->
                                    ToggleRow(item, item !in hiddenHud) { visible ->
                                        scope.launch { context.preferences.edit {
                                            val current = it[hudKey].orEmpty()
                                            it[hudKey] = if (visible) current - item else current + item
                                        } }
                                    }
                                }
                                Key("Restore default readouts", Modifier.fillMaxWidth()) { scope.launch { context.preferences.edit { it.remove(hudKey) } } }
                                if (instrument == ScopeMode.ZEBRA) {
                                    Precision("Clipping threshold", zebraLevel.toFloat(), 70f..100f, unit = "%") { zebraLevel = it.toInt() }
                                }
                                if (instrument == ScopeMode.PEAKING) {
                                    Precision("Edge sensitivity", edgeSensitivity.toFloat(), 0f..100f, unit = "%") { edgeSensitivity = it.toInt() }
                                }
                            }
                            Drawer.COLORIST -> {
                                if (autoLook) {
                                    val status = when {
                                        state.profile.hdr -> "Auto Look paused for HLG capture."
                                        state.pipeline == Pipeline.DIRECT -> "Auto Look paused in Direct."
                                        state.active -> "Auto Look locked to ${grade.look.name}."
                                        else -> autoReason
                                    }
                                    status?.let { Hint(it, Paper) }
                                }
                                AdaptiveLookPanel(autoPixels, grade, autoLook, adaptiveLook,
                                enabled = !state.active && state.pipeline != Pipeline.DIRECT, busy = generating,
                                toggleAuto = ::toggleAutoLook,
                                changeAdaptive = { adaptiveLook = it; autoPicker.reset() },
                                choose = { choice ->
                                    originalLooks.firstOrNull { it.name == choice.name }?.let {
                                        autoLook = false; autoReason = null; currentSaved = null
                                        edit(Grade(look = it, strength = choice.strength))
                                    }
                                }, generate = ::generateScene,
                                match = {
                                    referenceSource = autoPixels?.copyOf()
                                    referencePicker.launch(arrayOf("image/*"))
                                },
                                save = { saveName = grade.look.name; saveAs = false },
                                export = { grade.look.cube?.let { cube ->
                                    exportFile("generated-look.cube", buildString { cube.writeTo(this) })
                                } })
                            }
                            Drawer.PRODUCTION -> ProductionPanel(state, engine)
                            Drawer.REMOTE -> RemotePanel(engine.remote)
                            Drawer.SETTINGS -> {
                                Key("Microphone", Modifier.fillMaxWidth()) { drawer = Drawer.AUDIO }
                                Key("Production & motion", Modifier.fillMaxWidth(), enabled = !state.active) { drawer = Drawer.PRODUCTION }
                                Key("Paired camera remote", Modifier.fillMaxWidth(), enabled = !state.active) { drawer = Drawer.REMOTE }
                                ToggleRow("Left-handed landscape", left, !state.active) {
                                    scope.launch { context.preferences.edit { prefs -> prefs[leftKey] = it } }
                                }
                                Section("Performance profiles")
                                KeysRow {
                                    Key("Low load", enabled = !state.active && !state.photoMode) {
                                        engine.performancePreset(true)
                                        scope.launch { context.preferences.edit { it[liteKey] = true } }
                                    }
                                    Key("Balanced", enabled = !state.active && !state.photoMode) {
                                        engine.performancePreset(false)
                                        scope.launch { context.preferences.edit { it[liteKey] = false } }
                                    }
                                }
                                Hint("Low load prioritizes direct SDR recording. Balanced uses clean capture with preview grading. Both use advertised formats; actual FPS is measured.")
                                ToggleRow("Lite preview", state.lite, !state.active) { enabled ->
                                    engine.setLite(enabled)
                                    scope.launch { context.preferences.edit { it[liteKey] = enabled } }
                                }
                                Hint("Lite skips preview bloom and halation. Baked capture uses the full selected grade.")
                                Hint("Auto Look analyzes local color and light to pick a look before recording. A look stays fixed during each take.")
                                Key("Export device report") { exportFile("cinematic-device.json", deviceReport().toString(2)) }
                                Text(deviceReport().toString(2), style = Timecode, color = Secondary)
                            }
                            Drawer.LOOKS, Drawer.MEDIA, Drawer.VIDEO_REVIEW -> Unit
                        }
                    }
                }
            }
        }
    }
    saveAs?.let { preset ->
        AlertDialog(onDismissRequest = { saveAs = null },
            title = { Text(if (preset) "Save capture preset" else "Save look") },
            text = {
                OutlinedTextField(saveName, { saveName = it.take(64) }, label = { Text("Name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(enabled = saveName.isNotBlank(), onClick = {
                    val name = saveName.trim()
                    val value = grade
                    val config = if (preset) JSONObject().apply {
                        put("resolution", state.format?.label)
                        put("fps", state.fps ?: 0)
                        put("bitrate", state.bitrate)
                        put("pipeline", state.pipeline.name)
                        put("audio", state.audio)
                        put("guide", guide)
                        put("stabilization", state.stabilization)
                    } else null
                    val replace = currentSaved?.takeIf { !preset && it.capture == null && it.name == name }
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) {
                            if (replace != null) storage.save(name, value, config, replace.id)
                            else storage.save(name, value, config)
                        } }.onSuccess {
                            saved = listOf(it) + saved.filterNot { old -> old.id == it.id }
                            if (!preset) currentSaved = it
                            engine.tell("Saved ${it.name}.")
                        }.onFailure { engine.tell("Save failed. ${it.localizedMessage.orEmpty()}") }
                    }
                    saveAs = null
                }) { Text("Save") }
            }, dismissButton = { TextButton(onClick = { saveAs = null }) { Text("Cancel") } })
    }
}

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal val guides = listOf("Off", "Thirds", "16:9", "9:16", "1:1", "2.39:1")

@Composable
private fun Viewfinder(engine: CameraEngine, target: PreviewView, modifier: Modifier, guide: String,
                       available: Boolean, request: () -> Unit) {
    var focusTarget by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(focusTarget) {
        if (focusTarget != null) {
            delay(950)
            focusTarget = null
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (available) {
            AndroidView(factory = {
                var tapped: Offset? = null
                target.setOnClickListener {
                    val point = tapped ?: Offset(target.width / 2f, target.height / 2f)
                    focusTarget = point
                    engine.focus(point.x, point.y, false)
                }
                val detector = android.view.GestureDetector(it, object : android.view.GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent) = true
                    override fun onSingleTapUp(e: MotionEvent): Boolean {
                        tapped = Offset(e.x, e.y)
                        target.performClick()
                        tapped = null
                        return true
                    }
                    override fun onLongPress(e: MotionEvent) {
                        focusTarget = Offset(e.x, e.y)
                        engine.focus(e.x, e.y, true)
                    }
                })
                target.contentDescription = "Live camera viewfinder"
                target.setOnTouchListener { _, event -> detector.onTouchEvent(event) }
                engine.attach(target)
                target
            }, modifier = Modifier.fillMaxSize())
            if (guide != "Off") Canvas(Modifier.fillMaxSize()) {
                val color = Color.White.copy(alpha = .65f)
                val stroke = 1.dp.toPx()
                if (guide == "Thirds") {
                    for (n in 1..2) {
                        val x = size.width * n / 3
                        val y = size.height * n / 3
                        drawLine(color, Offset(x, 0f), Offset(x, size.height), stroke)
                        drawLine(color, Offset(0f, y), Offset(size.width, y), stroke)
                    }
                } else {
                    val ratio = when (guide) { "16:9" -> 16f / 9; "9:16" -> 9f / 16; "2.39:1" -> 2.39f; else -> 1f }
                    val width = minOf(size.width, size.height * ratio) * .94f
                    val height = width / ratio
                    drawRect(color, Offset((size.width - width) / 2, (size.height - height) / 2),
                        androidx.compose.ui.geometry.Size(width, height), style = Stroke(stroke))
                }
            }
            val point = focusTarget
            if (point != null) Canvas(Modifier.fillMaxSize()) {
                val radius = 21.dp.toPx()
                val corner = 8.dp.toPx()
                for (vertical in listOf(-1, 1)) for (horizontal in listOf(-1, 1)) {
                    val start = Offset(point.x + horizontal * radius, point.y + vertical * radius)
                    drawLine(Amber, start, start - Offset(horizontal * corner, 0f), 1.5.dp.toPx())
                    drawLine(Amber, start, start - Offset(0f, vertical * corner), 1.5.dp.toPx())
                }
            }
        } else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Camera access", style = MaterialTheme.typography.titleMedium)
            Hint("Allow camera access to open the viewfinder. Microphone access is requested when you record.")
            Key("Allow camera", action = request)
        }
    }
}

@Composable
internal fun CaptureStatus(state: CaptureState, notice: String?) {
    Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Hint(if (state.photoMode) "PHOTO · ${if (state.rawPhoto) "DNG" else "JPEG"}" else state.pipeline.label, if (state.pipeline == Pipeline.BAKED) Amber else Info)
            Hint(if (state.photoMode) "${state.bytes / (1024 * 1024)} MB free" else "~${state.remainingMinutes} min free")
        }
        if (state.active && state.audioMuted) Hint("MIC MUTED", Amber)
        if (state.active && state.audioInputChanged) Hint("Audio device changed", Amber)
        val level = state.amplitude
        if (level != null) {
            val db = (20 * log10(level.coerceIn(.001, 1.0))).toInt()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("MIC $db dBFS")
                LinearProgressIndicator(progress = { ((db + 60) / 60f).coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f), color = if (db >= -1) Record else Native, trackColor = Field)
            }
        }
        if (notice != null) Hint(notice, Amber)
    }
}

@Composable
private fun CompareKey(compare: Boolean, modifier: Modifier, toggle: (Boolean) -> Unit) {
    val action by rememberUpdatedState(toggle)
    Box(modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .background(Ink.copy(alpha = .84f), InstrumentShape)
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                action(true)
                try { tryAwaitRelease() } finally { action(false) }
            })
        }.compareAction(if (compare) "Restore look" else "Compare with original") { action(!compare) }, contentAlignment = Alignment.Center) {
        Hint(if (compare) "Before" else "A/B", if (compare) Amber else Paper)
    }
}

@Composable
private fun LibraryBody(panel: Drawer, modifier: Modifier, engine: CameraEngine, revision: Int,
                        export: (String, String) -> Unit, looks: @Composable () -> Unit) {
    if (panel == Drawer.MEDIA || panel == Drawer.VIDEO_REVIEW) {
        MediaPanel(engine, revision, export, modifier, openLatest = panel == Drawer.VIDEO_REVIEW)
    }
    else Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) { looks() }
}
