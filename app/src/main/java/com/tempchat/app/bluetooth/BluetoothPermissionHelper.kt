package com.tempchat.app.bluetooth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.tempchat.app.session.SessionRole

enum class BluetoothAvailability {
    UNSUPPORTED,
    DISABLED,
    READY,
}

/**
 * Determines which runtime permissions TempChat needs for the requested role on the current OS level.
 */
object BluetoothPermissionHelper {

    fun requiredPermissions(
        role: SessionRole,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): List<String> {
        if (role == SessionRole.NONE) return emptyList()

        return if (sdkInt >= Build.VERSION_CODES.S) {
            when (role) {
                SessionRole.HOST -> listOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                )

                SessionRole.PARTICIPANT -> listOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                )

                SessionRole.NONE -> emptyList()
            }
        } else {
            when (role) {
                // On Android 10-11, BLUETOOTH and BLUETOOTH_ADMIN are install-time permissions.
                SessionRole.HOST -> emptyList()
                // Discovery on Android 10-11 requires fine location runtime permission.
                SessionRole.PARTICIPANT -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
                SessionRole.NONE -> emptyList()
            }
        }
    }

    fun hasAllPermissions(
        context: Context,
        role: SessionRole,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        return requiredPermissions(role, sdkInt).all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }
}
