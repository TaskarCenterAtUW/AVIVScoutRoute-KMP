package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLLocationManager
import platform.CoreMotion.CMAttitudeReferenceFrameXMagneticNorthZVertical
import platform.CoreMotion.CMDeviceMotion
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyUncalibrated
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.darwin.NSObjectProtocol
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

@Composable
actual fun rememberCameraBearingSensor(): CameraBearingSensor {
    val sensor = remember { IosCameraBearingSensor() }
    // e.g. the form is closed while the camera is open: don't keep the sensors running
    DisposableEffect(sensor) { onDispose { sensor.onCameraCancelled() } }
    return sensor
}

/** Direction the back camera faces, from CoreMotion's gravity and calibrated magnetic field - the
 *  same computation as Android's SensorManager.getRotationMatrix(gravity, geomagnetic), so that it
 *  doesn't depend on the convention of CoreMotion's attitude matrix nor on whether the device is
 *  held in portrait or landscape. Magnetic north is corrected to true north with CoreLocation's
 *  heading (true minus magnetic), if it has one.
 *
 *  Like GoInfoGame-iOS (HeadingTracker in its CameraView.swift): the direction is tracked while the
 *  camera is open and the one at the moment the shutter is pressed is kept. The camera only closes
 *  after the user tapped "Use Photo" on its review screen, and by then the device usually is
 *  lowered or turned already. If the shutter press is not known (the notification below didn't
 *  come), the direction is measured after the camera closed, as before.
 *
 *  All state is only touched on the main thread. */
@OptIn(ExperimentalForeignApi::class)
private class IosCameraBearingSensor : CameraBearingSensor {
    private val motionManager = CMMotionManager()
    private val locationManager = CLLocationManager()

    /* While the camera is open: */
    private val observers = mutableListOf<NSObjectProtocol>()
    private var isTracking = false
    /** latest direction of the back camera, clockwise from magnetic north */
    private var latestBearing: Double? = null
    /** [latestBearing] when the shutter was pressed */
    private var shutterBearing: Double? = null

    override fun onCameraOpening() {
        stopTracking()
        if (!motionManager.isDeviceMotionAvailable()) return
        isTracking = true
        if (CLLocationManager.headingAvailable()) locationManager.startUpdatingHeading()

        val center = NSNotificationCenter.defaultCenter
        // UIImagePickerController (which FileKit's camera picker is) posts these when the shutter
        // is pressed and when "Retake" is tapped. Not public API, but what GoInfoGame-iOS uses too;
        // without them the direction is measured after the camera closed, as before
        observers += center.addObserverForName(
            name = "_UIImagePickerControllerUserDidCaptureItem",
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { _ -> if (isTracking) shutterBearing = latestBearing }
        observers += center.addObserverForName(
            name = "_UIImagePickerControllerUserDidRejectItem",
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { _ -> shutterBearing = null } // the next shutter press decides again

        val start = NSProcessInfo.processInfo.systemUptime
        motionManager.deviceMotionUpdateInterval = 1.0 / 30
        motionManager.startDeviceMotionUpdatesUsingReferenceFrame(
            CMAttitudeReferenceFrameXMagneticNorthZVertical,
            NSOperationQueue.mainQueue
        ) { motion, _ ->
            if (motion == null || !isTracking) return@startDeviceMotionUpdatesUsingReferenceFrame
            // the first readings can still carry an old state
            if (NSProcessInfo.processInfo.systemUptime - start < SETTLE_SECONDS) return@startDeviceMotionUpdatesUsingReferenceFrame
            val reading = readMagneticBearing(motion) ?: return@startDeviceMotionUpdatesUsingReferenceFrame
            latestBearing = reading.bearing
        }
    }

    override fun onCameraCancelled() {
        stopTracking()
        locationManager.stopUpdatingHeading()
    }

    override suspend fun awaitBearing(position: LatLon?): Float? = withContext(Dispatchers.Main) {
        val atShutter = shutterBearing
        stopTracking()
        try {
            measureTrueBearing(atShutter)
        } finally {
            locationManager.stopUpdatingHeading()
        }
    }

    /** The true bearing for the given magnetic [atShutter] bearing, or else for a fresh reading */
    private suspend fun measureTrueBearing(atShutter: Double?): Float? {
        if (!motionManager.isDeviceMotionAvailable()) return null
        // still running if the camera was opened with onCameraOpening
        if (CLLocationManager.headingAvailable()) locationManager.startUpdatingHeading()
        val magneticBearing = atShutter
            ?: withTimeoutOrNull(TIMEOUT_MILLIS) { awaitMagneticBearing() }
            ?: return null
        val declination = locationManager.heading?.let { heading ->
            if (heading.trueHeading >= 0) (heading.trueHeading - heading.magneticHeading) else null
        } ?: 0.0
        return ((magneticBearing + declination).toFloat()).mod(360f)
    }

    private fun stopTracking() {
        if (isTracking) motionManager.stopDeviceMotionUpdates()
        isTracking = false
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        latestBearing = null
        shutterBearing = null
    }

    /** Waits for the first calibrated reading after a short settle time */
    private suspend fun awaitMagneticBearing(): Double? = suspendCancellableCoroutine { cont ->
        val start = NSProcessInfo.processInfo.systemUptime
        motionManager.deviceMotionUpdateInterval = 1.0 / 30
        motionManager.startDeviceMotionUpdatesUsingReferenceFrame(
            CMAttitudeReferenceFrameXMagneticNorthZVertical,
            NSOperationQueue.mainQueue
        ) { motion, _ ->
            if (motion == null || !cont.isActive) return@startDeviceMotionUpdatesUsingReferenceFrame
            // the first readings can still carry an old state
            if (NSProcessInfo.processInfo.systemUptime - start < SETTLE_SECONDS) return@startDeviceMotionUpdatesUsingReferenceFrame
            val reading = readMagneticBearing(motion) ?: return@startDeviceMotionUpdatesUsingReferenceFrame
            motionManager.stopDeviceMotionUpdates()
            cont.resume(reading.bearing)
        }
        cont.invokeOnCancellation { motionManager.stopDeviceMotionUpdates() }
    }

    /** null if the magnetometer isn't calibrated yet, else the reading, whose bearing is null if
     *  the camera points (almost) straight up or down */
    private fun readMagneticBearing(motion: CMDeviceMotion): Reading? {
        val (accuracy, mx, my, mz) = motion.magneticField.useContents {
            listOf(accuracy.toDouble(), field.x, field.y, field.z)
        }
        if (accuracy.toInt() == CMMagneticFieldCalibrationAccuracyUncalibrated) return null
        // CoreMotion's gravity points down, Android's accelerometer "up"
        val (ax, ay, az) = motion.gravity.useContents { listOf(-x, -y, -z) }
        return Reading(backCameraBearing(ax, ay, az, mx, my, mz))
    }

    private class Reading(val bearing: Double?)

    /** a = up, m = magnetic field, both in device coordinates. Like getRotationMatrix:
     *  h = m × a (east), n = a × h (magnetic north). The back camera looks along -Z. */
    private fun backCameraBearing(
        ax: Double, ay: Double, az: Double,
        mx: Double, my: Double, mz: Double,
    ): Double? {
        var hx = my * az - mz * ay
        var hy = mz * ax - mx * az
        var hz = mx * ay - my * ax
        val hNorm = sqrt(hx * hx + hy * hy + hz * hz)
        val aNorm = sqrt(ax * ax + ay * ay + az * az)
        if (hNorm < 0.1 || aNorm < 0.1) return null // free fall or right at a magnetic pole
        hx /= hNorm; hy /= hNorm; hz /= hNorm
        val nax = ax / aNorm; val nay = ay / aNorm; val naz = az / aNorm
        val nz = nax * hy - nay * hx // z component of n = a × h
        val east = -hz
        val north = -nz
        if (hypot(east, north) < MIN_HORIZONTAL) return null
        return atan2(east, north) * 180 / PI
    }

    private companion object {
        const val TIMEOUT_MILLIS = 1500L
        const val SETTLE_SECONDS = 0.2
        /** sin(~10°): pointing more steeply up or down than that, the direction is meaningless */
        const val MIN_HORIZONTAL = 0.17
    }
}
