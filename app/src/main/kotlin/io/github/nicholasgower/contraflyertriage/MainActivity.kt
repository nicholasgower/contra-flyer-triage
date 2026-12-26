package io.github.nicholasgower.contraflyertriage

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import com.google.mlkit.vision.common.InputImage
import io.github.nicholasgower.contraflyertriage.trial.FrameReader
import io.github.nicholasgower.contraflyertriage.trial.Overlay
import io.github.nicholasgower.contraflyertriage.trial.TableRenderer
import io.github.nicholasgower.contraflyertriage.trial.Trial
import io.github.nicholasgower.contraflyertriage.trial.TrialLog
import io.github.nicholasgower.contraflyertriage.trial.TrialScreen
import io.github.nicholasgower.contraflyertriage.trial.takeCloseUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Trial build: measures reading, edge finding, pin drift, speed and heat on a real phone. */
class MainActivity : ComponentActivity() {
    private val readerThread = Executors.newSingleThreadExecutor()
    private lateinit var log: TrialLog
    private lateinit var reader: FrameReader
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: TableRenderer
    private var session: Session? = null
    private var configs: List<CameraConfig> = emptyList()
    private var configIndex = 0
    private var installRequested = false
    private var arRunning = false

    private var overlay by mutableStateOf(Overlay())
    private var message by mutableStateOf<String?>(null)
    private var running by mutableStateOf<Trial?>(null)
    private var sizeLabel by mutableStateOf("")

    private val askForCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "The camera is needed. Allow it in the phone's settings for this app."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        log = TrialLog(this)
        reader = FrameReader()
        glView = GLSurfaceView(this)
        renderer = TableRenderer(
            reader,
            readerThread,
            log,
            runOnGl = { glView.queueEvent(it) },
            displayRotation = ::displayRotation,
            publish = { overlay = it },
        )
        glView.preserveEGLContextOnPause = true
        glView.setEGLContextClientVersion(2)
        glView.setRenderer(renderer)
        log.write(
            "start",
            "model" to Build.MODEL,
            "android" to Build.VERSION.SDK_INT,
            "internetAllowed" to
                (checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED),
        )
        ArCoreApk.getInstance().checkAvailabilityAsync(this) { log.write("arcore", "availability" to it.name) }
        if (!hasCamera()) askForCamera.launch(Manifest.permission.CAMERA)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { watchHeat() } }
        setContent {
            MaterialTheme {
                AndroidView({ glView }, Modifier.fillMaxSize())
                TrialScreen(overlay, message, running, sizeLabel, ::choose, ::closeUp, ::nextSize)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasCamera() && prepareSession()) startAr()
    }

    override fun onPause() {
        stopAr()
        super.onPause()
    }

    override fun onDestroy() {
        renderer.session = null
        val closing = session
        readerThread.execute {
            reader.close()
            closing?.close()
            log.close()
        }
        readerThread.shutdown()
        super.onDestroy()
    }

    private fun hasCamera() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun displayRotation() =
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).rotation

    private fun prepareSession(): Boolean {
        if (session != null) return true
        try {
            val status = ArCoreApk.getInstance().requestInstall(this, !installRequested)
            log.write("arcore", "install" to status.name)
            if (status == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                installRequested = true
                return false
            }
            val created = Session(this)
            configs = readConfigs(created)
            created.cameraConfig = configs[configIndex]
            created.configure(
                Config(created).apply {
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                },
            )
            renderer.sensorOrientation = checkNotNull(
                getSystemService(CameraManager::class.java)
                    .getCameraCharacteristics(created.cameraConfig.cameraId)
                    .get(CameraCharacteristics.SENSOR_ORIENTATION),
            )
            session = created
            renderer.session = created
            noteSize()
            return true
        } catch (e: UnavailableException) {
            log.write("error", "message" to e.toString())
            message = "ARCore is not available: ${e.javaClass.simpleName}"
            return false
        }
    }

    /** Logs every camera setup ARCore offers, then returns one per image size, largest first. */
    private fun readConfigs(session: Session): List<CameraConfig> {
        val all = session.getSupportedCameraConfigs(CameraConfigFilter(session))
        all.forEach {
            log.write(
                "config",
                "camera" to it.cameraId,
                "image" to it.imageSize.toString(),
                "texture" to it.textureSize.toString(),
                "fps" to it.fpsRange.toString(),
                "depth" to it.depthSensorUsage.name,
            )
        }
        return all.sortedWith(compareBy({ -it.imageSize.width * it.imageSize.height }, { it.fpsRange.upper }))
            .distinctBy { it.imageSize }
    }

    private fun startAr() {
        val session = session ?: return
        if (arRunning) return
        session.resume()
        glView.onResume()
        arRunning = true
    }

    private fun stopAr() {
        if (!arRunning) return
        // The GL thread must stop first, because it uses the session.
        glView.onPause()
        session?.pause()
        arRunning = false
    }

    private fun choose(trial: Trial?) {
        log.write("trial", "from" to running?.name, "to" to trial?.name)
        log.test = trial?.name ?: "none"
        running = trial
        renderer.saveEvery = trial?.saveEvery
        if (trial != null) glView.queueEvent(renderer::clearPins)
    }

    private fun nextSize() {
        val session = session ?: return
        configIndex = (configIndex + 1) % configs.size
        glView.queueEvent(renderer::clearPins)
        stopAr()
        session.cameraConfig = configs[configIndex]
        startAr()
        noteSize()
    }

    private fun noteSize() {
        val size = configs[configIndex].imageSize
        sizeLabel = "${size.width}x${size.height}"
        log.write("size", "image" to sizeLabel)
    }

    /** Pauses ARCore, takes one full-size photo, then checks that ARCore finds the table again. */
    private fun closeUp() {
        message = "Hold still"
        lifecycleScope.launch {
            val start = SystemClock.elapsedRealtime()
            stopAr()
            try {
                val photo = takeCloseUp(this@MainActivity, this@MainActivity, displayRotation())
                val taken = SystemClock.elapsedRealtime()
                resumeAfterCloseUp()
                val resumed = SystemClock.elapsedRealtime()
                val lines = withContext(readerThread.asCoroutineDispatcher()) {
                    val input = InputImage.fromBitmap(photo.bitmap, photo.rotation)
                    reader.readLines(input, photo.rotation, photo.bitmap.width, photo.bitmap.height)
                }
                log.write(
                    "closeup",
                    "size" to "${photo.bitmap.width}x${photo.bitmap.height}",
                    "photoMs" to taken - start,
                    "resumeMs" to resumed - taken,
                    "readMs" to SystemClock.elapsedRealtime() - resumed,
                    "file" to log.save(photo.jpeg),
                    "lines" to lines.map { mapOf("text" to it.text, "heightPx" to it.heightPx) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.write("error", "message" to "close-up: $e")
                resumeAfterCloseUp()
            } finally {
                message = null
            }
        }
    }

    private suspend fun resumeAfterCloseUp() {
        repeat(20) {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            try {
                startAr()
                return
            } catch (_: CameraNotAvailableException) {
                delay(100)
            }
        }
        log.write("error", "message" to "ARCore did not get the camera back")
    }

    private suspend fun watchHeat() {
        val power = getSystemService(PowerManager::class.java)
        while (true) {
            val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            log.write(
                "heat",
                "batteryC" to battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)?.div(10f),
                "level" to battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                "plugged" to battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1),
                "thermalStatus" to if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null,
                "headroom" to if (Build.VERSION.SDK_INT >= 30) power.getThermalHeadroom(10) else null,
            )
            delay(10_000)
        }
    }
}
