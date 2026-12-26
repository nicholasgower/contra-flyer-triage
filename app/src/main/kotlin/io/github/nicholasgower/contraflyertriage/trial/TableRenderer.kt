package io.github.nicholasgower.contraflyertriage.trial

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Anchor
import com.google.ar.core.Camera
import com.google.ar.core.Frame
import com.google.ar.core.ImageMetadata
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.MetadataNotFoundException
import com.google.ar.core.exceptions.NotTrackingException
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.exceptions.ResourceExhaustedException
import com.google.ar.core.exceptions.SessionPausedException
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class Mark(val at: Vec2, val text: String, val isDate: Boolean)

/** What to draw over the camera picture, in view pixels. */
class Overlay(
    val marks: List<Mark> = emptyList(),
    val quads: List<List<Vec2>> = emptyList(),
    val status: String = "Starting",
)

/** Runs ARCore on the GL thread, hands frames to the reader and keeps the pins. */
class TableRenderer(
    private val reader: FrameReader,
    private val readerThread: ExecutorService,
    private val log: TrialLog,
    private val runOnGl: (() -> Unit) -> Unit,
    private val displayRotation: () -> Int,
    private val publish: (Overlay) -> Unit,
) : GLSurfaceView.Renderer {
    @Volatile
    var session: Session? = null

    /** Clockwise turn of the camera sensor relative to the phone, in degrees. */
    @Volatile
    var sensorOrientation = 90

    /** Milliseconds between saved frames, or null to save none. */
    @Volatile
    var saveEvery: Long? = null

    private val background = CameraBackground()
    private val pins = Pins(::placeAnchor)
    private val busy = AtomicBoolean()
    private var width = 1
    private var height = 1
    private var plane: Plane? = null
    private var trackingState = ""
    private var lastSaved = 0L
    private var lastPosition: Vec3? = null
    private var lastTimestamp = 0L
    private var frames = 0
    private var reads = 0
    private var countingSince = 0L
    private var quads: List<List<Vec3>> = emptyList()
    private var readStatus = "No text read yet"
    private var rate = ""

    /** Call on the GL thread. */
    fun clearPins() {
        pins.clear()
        quads = emptyList()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = background.create()

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        this.width = width
        this.height = height
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val session = session ?: return
        val rotation = displayRotation()
        try {
            session.setCameraTextureName(background.texture)
            session.setDisplayGeometry(rotation, width, height)
            val frame = session.update()
            if (frame.timestamp == 0L) return
            background.draw(frame)
            follow(session, frame, rotation)
        } catch (e: CameraNotAvailableException) {
            log.write("error", "message" to e.toString())
        } catch (_: SessionPausedException) {
            // The close-up button has just taken the camera.
        }
    }

    private fun follow(session: Session, frame: Frame, rotation: Int) {
        val camera = frame.camera
        val isNew = frame.timestamp != lastTimestamp
        if (isNew) frames++
        noteTracking(camera)
        if (camera.trackingState != TrackingState.TRACKING) {
            publish(Overlay(status = "Tracking lost: ${camera.trackingFailureReason}"))
            lastPosition = null
            lastTimestamp = frame.timestamp
            return
        }
        val view = camera.view()
        val seconds = (frame.timestamp - lastTimestamp) / 1e9f
        val speed = lastPosition?.takeIf { isNew }?.let { (view.position - it).length / seconds }
        lastPosition = view.position
        lastTimestamp = frame.timestamp
        val table = findTable(session, view)
        if (isNew && table != null && busy.compareAndSet(false, true)) {
            if (!startRead(frame, view, table, speed, rotation)) busy.set(false)
        }
        countRates()
        show(camera, table)
    }

    private fun noteTracking(camera: Camera) {
        val state = "${camera.trackingState} ${camera.trackingFailureReason}"
        if (state != trackingState) log.write("tracking", "state" to state)
        trackingState = state
    }

    /** The nearest horizontal surface under the middle of the picture, or the last one used. */
    private fun findTable(session: Session, view: CameraView): TablePlane? {
        val center = Vec2(view.cx, view.cy)
        val nearest = session.getAllTrackables(Plane::class.java)
            .filter {
                it.trackingState == TrackingState.TRACKING && it.subsumedBy == null &&
                    it.type == Plane.Type.HORIZONTAL_UPWARD_FACING
            }
            .mapNotNull { plane -> view.onPlane(center, plane.table())?.let { plane to it } }
            .filter { (plane, hit) -> plane.isPoseInPolygon(Pose.makeTranslation(hit.x, hit.y, hit.z)) }
            .minByOrNull { (_, hit) -> (hit - view.position).length }
            ?.first
        val chosen = nearest
            ?: plane?.let { it.subsumedBy ?: it }?.takeIf { it.trackingState == TrackingState.TRACKING }
        if (chosen != plane) log.write("plane", "height" to chosen?.centerPose?.ty())
        plane = chosen
        return chosen?.table()
    }

    private fun startRead(
        frame: Frame,
        view: CameraView,
        table: TablePlane,
        speed: Float?,
        displayRotation: Int,
    ): Boolean {
        val image = try {
            frame.acquireCameraImage().use { it.toNv21() }
        } catch (_: NotYetAvailableException) {
            return false
        } catch (_: ResourceExhaustedException) {
            return false
        }
        val exposure = try {
            frame.imageMetadata.getLong(ImageMetadata.SENSOR_EXPOSURE_TIME) / 1e6f
        } catch (_: NotYetAvailableException) {
            null
        } catch (_: MetadataNotFoundException) {
            null
        }
        val pinsThen = pins.positions()
        val now = SystemClock.elapsedRealtime()
        val saved = saveEvery?.takeIf { now - lastSaved >= it }?.let {
            lastSaved = now
            log.save(image)
        }
        val rotation = (sensorOrientation - displayRotation * 90 + 360) % 360
        readerThread.execute {
            try {
                val reading = reader.read(image, rotation)
                runOnGl { finishRead(image, reading, view, table, pinsThen, speed, exposure, saved) }
            } catch (e: Exception) {
                log.write("error", "message" to e.toString())
            } finally {
                busy.set(false)
            }
        }
        return true
    }

    private fun finishRead(
        image: Nv21,
        reading: Reading,
        view: CameraView,
        table: TablePlane,
        pinsThen: Map<String, Vec3>,
        speed: Float?,
        exposure: Float?,
        saved: String?,
    ) {
        reads++
        val placed = reading.lines.mapNotNull { line -> view.onPlane(line.center, table)?.let { line to it } }
        val offsets = pins.update(placed.map { (line, at) -> Sighting(line.text, at) }, pinsThen)
        quads = reading.quads.mapNotNull { quad ->
            quad.mapNotNull { view.onPlane(it, table) }.takeIf { it.size == 4 }
        }
        val distance = view.onPlane(Vec2(view.cx, view.cy), table)?.let { (it - view.position).length }
        readStatus = "%.0f cm away, %d lines, %d dates, %d edges, %d ms".format(
            (distance ?: Float.NaN) * 100,
            reading.lines.size,
            reading.lines.count { looksLikeDate(it.text) },
            quads.size,
            reading.textMs + reading.quadMs,
        ) + (offsets.maxOfOrNull { it.meters }?.let { "\nLargest pin error %.1f cm".format(it * 100) } ?: "")
        log.write(
            "read",
            "size" to "${image.width}x${image.height}",
            "textMs" to reading.textMs,
            "quadMs" to reading.quadMs,
            "distance" to distance,
            "camera" to view.position,
            "speed" to speed,
            "exposureMs" to exposure,
            "frame" to saved,
            "lines" to placed.map { (line, at) ->
                val lineDistance = (at - view.position).length
                mapOf(
                    "text" to line.text,
                    "date" to looksLikeDate(line.text),
                    "heightPx" to line.heightPx,
                    "heightMm" to line.heightPx * lineDistance / view.fy * 1000,
                    "distance" to lineDistance,
                    "confidence" to line.confidence,
                    "angle" to line.angle,
                    "at" to at,
                )
            },
            "quads" to quads.map { q ->
                mapOf("corners" to q, "sidesCm" to q.indices.map { (q[(it + 1) % 4] - q[it]).length * 100 })
            },
            "offsets" to offsets.map { mapOf("key" to it.key, "date" to it.isDate, "cm" to it.meters * 100) },
        )
    }

    private fun countRates() {
        val now = SystemClock.elapsedRealtime()
        if (countingSince == 0L) countingSince = now
        val seconds = (now - countingSince) / 1000f
        if (seconds < 5) return
        rate = "%.0f frames and %.1f reads per second".format(frames / seconds, reads / seconds)
        log.write("rate", "fps" to frames / seconds, "readsPerSecond" to reads / seconds, "pins" to pins.all.size)
        frames = 0
        reads = 0
        countingSince = now
    }

    private fun show(camera: Camera, table: TablePlane?) {
        val viewMatrix = FloatArray(16)
        val projection = FloatArray(16)
        val both = FloatArray(16)
        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projection, 0, 0.05f, 20f)
        Matrix.multiplyMM(both, 0, projection, 0, viewMatrix, 0)
        val marks = pins.all.mapNotNull { line ->
            line.pin.position?.let { toScreen(it, both, width, height) }?.let { Mark(it, line.text, line.isDate) }
        }
        val outlines = quads.mapNotNull { quad ->
            quad.mapNotNull { toScreen(it, both, width, height) }.takeIf { it.size == 4 }
        }
        val status = if (table == null) {
            "Looking for the table. Move the phone slowly from side to side."
        } else {
            "$readStatus\n$rate"
        }
        publish(Overlay(marks, outlines, status))
    }

    private fun placeAnchor(at: Vec3): Pin? = try {
        session?.createAnchor(Pose.makeTranslation(at.x, at.y, at.z))?.let(::AnchorPin)
    } catch (_: NotTrackingException) {
        null
    } catch (_: SessionPausedException) {
        null
    } catch (_: ResourceExhaustedException) {
        null
    }

    private class AnchorPin(private val anchor: Anchor) : Pin {
        override val position
            get() = anchor.takeIf { it.trackingState == TrackingState.TRACKING }?.pose
                ?.let { Vec3(it.tx(), it.ty(), it.tz()) }

        override fun remove() = anchor.detach()
    }

    private fun Camera.view(): CameraView {
        val matrix = FloatArray(16)
        pose.toMatrix(matrix, 0)
        val (fx, fy) = imageIntrinsics.focalLength
        val (cx, cy) = imageIntrinsics.principalPoint
        return CameraView(matrix, fx, fy, cx, cy)
    }

    private fun Plane.table(): TablePlane {
        val up = centerPose.yAxis
        return TablePlane(Vec3(centerPose.tx(), centerPose.ty(), centerPose.tz()), Vec3(up[0], up[1], up[2]))
    }
}
