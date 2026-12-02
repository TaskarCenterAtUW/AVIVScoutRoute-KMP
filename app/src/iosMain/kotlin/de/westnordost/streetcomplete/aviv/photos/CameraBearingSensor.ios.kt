package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLLocationManager
import platform.CoreMotion.CMAttitudeReferenceFrameXMagneticNorthZVertical
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyUncalibrated
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

@Composable
actual fun rememberCameraBearingSensor(): CameraBearingSensor = remember { IosCameraBearingSensor() }

/** Direction the back camera faces, from CoreMotion's gravity and calibrated magnetic field - the
 *  same computation as Android's SensorManager.getRotationMatrix(gravity, geomagnetic), so that it
 *  doesn't depend on the convention of CoreMotion's attitude matrix. Magnetic north is corrected to
 *  true north with CoreLocation's heading (true minus magnetic), if it has one.
 *
 *  NOTE: not verified on a real iPhone yet (the simulator has no motion sensors). */
@OptIn(ExperimentalForeignApi::class)
private class IosCameraBearingSensor : CameraBearingSensor {
    private val motionManager = CMMotionManager()
    private val locationManager = CLLocationManager()

    override suspend fun awaitBearing(position: LatLon?): Float? {
        if (!motionManager.isDeviceMotionAvailable()) return null
        if (CLLocationManager.headingAvailable()) locationManager.startUpdatingHeading()
        try {
            val magneticBearing = withTimeoutOrNull(TIMEOUT_MILLIS) { awaitMagneticBearing() } ?: return null
            val declination = locationManager.heading?.let { heading ->
                if (heading.trueHeading >= 0) (heading.trueHeading - heading.magneticHeading) else null
            } ?: 0.0
            return ((magneticBearing + declination).toFloat()).mod(360f)
        } finally {
            locationManager.stopUpdatingHeading()
        }
    }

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
            val (accuracy, mx, my, mz) = motion.magneticField.useContents {
                listOf(accuracy.toDouble(), field.x, field.y, field.z)
            }
            if (accuracy.toInt() == CMMagneticFieldCalibrationAccuracyUncalibrated) return@startDeviceMotionUpdatesUsingReferenceFrame
            // CoreMotion's gravity points down, Android's accelerometer "up"
            val (ax, ay, az) = motion.gravity.useContents { listOf(-x, -y, -z) }
            motionManager.stopDeviceMotionUpdates()
            cont.resume(backCameraBearing(ax, ay, az, mx, my, mz))
        }
        cont.invokeOnCancellation { motionManager.stopDeviceMotionUpdates() }
    }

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
