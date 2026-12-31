/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.github.n0rthisle.applepods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import android.util.Log
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import org.lsposed.hiddenapibypass.HiddenApiBypass

internal const val AIRPODS_ATT_PSM = 0x001f

object BluetoothConnectionManager {
    @Volatile var aacpSocket: BluetoothSocket? = null
}

internal fun BluetoothSocket.asAttTransport(): AttTransport = object : AttTransport {
    override val input get() = this@asAttTransport.inputStream
    override val output get() = this@asAttTransport.outputStream
    override fun connect() = this@asAttTransport.connect()
    override fun close() = this@asAttTransport.close()
}

@SuppressLint("MissingPermission")
internal fun listenForAirPodsAtt(
    adapter: BluetoothAdapter,
    target: BluetoothDevice,
): AttListener {
    // The public L2CAP server API only supports LE. AirPods use a fixed BR/EDR PSM.
    val server = try {
        HiddenApiBypass.invoke(
            BluetoothAdapter::class.java, adapter, "listenUsingL2capOn", AIRPODS_ATT_PSM
        ) as BluetoothServerSocket
    } catch (e: InvocationTargetException) {
        throw IOException("Could not register the BR/EDR ATT listener", e.targetException)
    } catch (e: LinkageError) {
        throw IOException("BR/EDR ATT listener is unavailable", e)
    }
    return object : AttListener {
        override fun accept(): AttTransport {
            while (true) {
                val socket = server.accept()
                try {
                    if (socket.remoteDevice == target &&
                        socket.remoteDevice.bondState == BluetoothDevice.BOND_BONDED) {
                        return socket.asAttTransport()
                    }
                } catch (e: Exception) {
                    runCatching { socket.close() }
                    throw e
                }
                socket.close()
            }
        }

        override fun close() = server.close()
    }
}

fun createBluetoothSocket(
    adapter: BluetoothAdapter, device: BluetoothDevice, uuid: ParcelUuid, psm: Int
): BluetoothSocket {
    val type = 3 // L2CAP
    val constructorSpecs = listOf(
        arrayOf(adapter, device, type, true, true, psm, uuid), // A16QPR3
        arrayOf(device, type, true, true, psm, uuid),
        arrayOf(device, type, 1, true, true, psm, uuid),
        arrayOf(type, 1, true, true, device, psm, uuid),
        arrayOf(type, true, true, device, psm, uuid)
    )

    val constructors = BluetoothSocket::class.java.declaredConstructors
    Log.d("createSocket<psm>", "BluetoothSocket has ${constructors.size} constructors:")

    constructors.forEachIndexed { index, constructor ->
        val params = constructor.parameterTypes.joinToString(", ") { it.simpleName }
        Log.d("createSocket<psm>", "Constructor $index: ($params)")
    }

    var lastException: Exception? = null
    var attemptedConstructors = 0

    for ((index, params) in constructorSpecs.withIndex()) {
        try {
            Log.d("createSocket<psm>", "Trying constructor signature #${index + 1}")
            attemptedConstructors++

            val paramTypes =
                params.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
            val constructor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
            constructor.isAccessible = true
            return constructor.newInstance(*params) as BluetoothSocket

        } catch (e: Exception) {
            Log.e("createSocket<psm>", "Constructor signature #${index + 1} failed: ${e.message}")
            lastException = e
        }
    }

    val errorMessage =
        "Failed to create BluetoothSocket after trying $attemptedConstructors constructor signatures"
    Log.e("createSocket<psm>", errorMessage)
    throw lastException ?: IllegalStateException(errorMessage)
}
