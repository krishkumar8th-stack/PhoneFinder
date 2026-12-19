package com.krish.phonefinder

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

class BleAdvertiser(context: Context) {

    private val appContext = context.applicationContext

    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE)
                as BluetoothManager

    private val serviceUuid = UUID.fromString(
        "7a1f0001-8b2c-4d3e-9f10-123456789abc"
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeAdvertiser: BluetoothLeAdvertiser? = null

    private var isStarting = false
    private var isAdvertising = false

    var onStatusChanged: ((String) -> Unit)? = null

    private fun updateStatus(message: String) {
        Log.d("PhoneFinderBLE", message)

        mainHandler.post {
            onStatusChanged?.invoke(message)
        }
    }

    private val callback = object : AdvertiseCallback() {

        override fun onStartSuccess(
            settingsInEffect: AdvertiseSettings?
        ) {
            isStarting = false
            isAdvertising = true

            updateStatus("BLE ADVERTISING STARTED SUCCESSFULLY")
        }

        override fun onStartFailure(errorCode: Int) {

            isStarting = false
            isAdvertising = false
            activeAdvertiser = null

            val message = when (errorCode) {

                ADVERTISE_FAILED_ALREADY_STARTED ->
                    "Advertising already started"

                ADVERTISE_FAILED_DATA_TOO_LARGE ->
                    "Advertising data too large"

                ADVERTISE_FAILED_FEATURE_UNSUPPORTED ->
                    "BLE advertising unsupported"

                ADVERTISE_FAILED_INTERNAL_ERROR ->
                    "Internal Bluetooth error"

                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS ->
                    "Too many advertisers"

                else ->
                    "Unknown advertising error"
            }

            updateStatus(
                "ADVERTISING FAILED: $message (Code: $errorCode)"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startAdvertising(): Boolean {

        if (isAdvertising || isStarting) {
            updateStatus("Advertising already active or starting")
            return true
        }

        try {

            val adapter: BluetoothAdapter? =
                bluetoothManager.adapter

            if (adapter == null) {
                updateStatus("Bluetooth adapter unavailable")
                return false
            }

            if (!adapter.isEnabled) {
                updateStatus("Bluetooth is OFF")
                return false
            }

            val advertiser = adapter.bluetoothLeAdvertiser

            if (advertiser == null) {
                updateStatus("BLE advertising not supported")
                return false
            }

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(
                    AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
                )
                .setTxPowerLevel(
                    AdvertiseSettings.ADVERTISE_TX_POWER_HIGH
                )
                .setConnectable(true)
                .setTimeout(0)
                .build()

            val data = AdvertiseData.Builder()
                .addServiceUuid(ParcelUuid(serviceUuid))
                .setIncludeDeviceName(false)
                .build()

            activeAdvertiser = advertiser
            isStarting = true

            advertiser.startAdvertising(
                settings,
                data,
                callback
            )

            updateStatus("Advertising request submitted")

            return true

        } catch (e: SecurityException) {

            isStarting = false
            isAdvertising = false
            activeAdvertiser = null

            updateStatus("Bluetooth permission missing")

            Log.e("PhoneFinderBLE", "Permission error", e)

            return false

        } catch (e: Exception) {

            isStarting = false
            isAdvertising = false
            activeAdvertiser = null

            updateStatus("Advertising error: ${e.message}")

            Log.e("PhoneFinderBLE", "Advertising error", e)

            return false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising() {

        try {

            activeAdvertiser?.stopAdvertising(callback)

            updateStatus("BLE ADVERTISING STOPPED")

        } catch (e: SecurityException) {

            updateStatus("Bluetooth permission missing while stopping")

            Log.e("PhoneFinderBLE", "Stop permission error", e)

        } catch (e: Exception) {

            updateStatus("Advertising stop error: ${e.message}")

            Log.e("PhoneFinderBLE", "Stop advertising error", e)

        } finally {

            activeAdvertiser = null
            isAdvertising = false
            isStarting = false
        }
    }

    fun isCurrentlyAdvertising(): Boolean {
        return isAdvertising
    }
}