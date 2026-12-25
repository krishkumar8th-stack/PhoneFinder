package com.krish.phonefinder

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID

class BleScanner(context: Context) {

    private val appContext = context.applicationContext

    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE)
                as BluetoothManager

    private val serviceUuid = UUID.fromString(
        "7a1f0001-8b2c-4d3e-9f10-123456789abc"
    )

    private var scanCallback: ScanCallback? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    private val discoveredDevices = mutableMapOf<String, String>()

    private var nextDeviceNumber = 1

    // Existing status callback
    var onStatusChanged: ((String) -> Unit)? = null

    var onRelayBeaconFound: ((String, Int) -> Unit)? = null

    // NEW: Device ID + Bluetooth address callback
    var onDeviceAddressFound: ((String, String) -> Unit)? = null

    private fun updateStatus(message: String) {

        Log.d("PhoneFinderBLE", message)

        mainHandler.post {
            onStatusChanged?.invoke(message)
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanning(
        onDeviceFound: (String, Int) -> Unit,
        onError: (String) -> Unit,
        relayOnly: Boolean = false
    ) {

        if (scanCallback != null) {
            onError("Scanning is already running")
            return
        }

        val adapter = bluetoothManager.adapter

        if (adapter == null) {
            onError("Bluetooth adapter unavailable")
            return
        }

        try {

            if (!adapter.isEnabled) {
                onError("Bluetooth is OFF")
                return
            }

            val scanner = adapter.bluetoothLeScanner

            if (scanner == null) {
                onError("BLE scanning is not supported")
                return
            }

            discoveredDevices.clear()
            nextDeviceNumber = 1

            val settings = ScanSettings.Builder()
                .setScanMode(
                    if (relayOnly) ScanSettings.SCAN_MODE_LOW_LATENCY
                    else ScanSettings.SCAN_MODE_LOW_POWER
                )
                .build()

            fun processResult(result: ScanResult) {

                val manufacturerToken = result.scanRecord?.getManufacturerSpecificData(0xFFFF)
                if (manufacturerToken != null) {
                    Log.d("PhoneFinderBLE", "Manufacturer payload found: id=0xFFFF, bytes=${manufacturerToken.size}, RSSI=${result.rssi}")
                    if (manufacturerToken.size == 12) {
                        val token = manufacturerToken.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                        Log.i("PhoneFinderBLE", "RELAY BEACON DETECTED | tokenLength=${token.length} | RSSI=${result.rssi}")
                        mainHandler.post { onRelayBeaconFound?.invoke(token, result.rssi) }
                    } else {
                        Log.w("PhoneFinderBLE", "Ignoring relay manufacturer payload with unexpected length: ${manufacturerToken.size}")
                    }
                }

                val uuids = result.scanRecord?.serviceUuids

                Log.d(
                    "PhoneFinderBLE",
                    "RAW DEVICE | RSSI=${result.rssi} | UUIDs=$uuids"
                )

                val isOurDevice = uuids?.any {
                    it.uuid == serviceUuid
                } == true

                if (!isOurDevice) return

                val address = result.device.address

                val deviceId = discoveredDevices.getOrPut(address) {
                    "Device ${nextDeviceNumber++}"
                }

                Log.d(
                    "PhoneFinderBLE",
                    "PHONE FINDER DEVICE FOUND | $deviceId | RSSI=${result.rssi}"
                )

                mainHandler.post {

                    // Existing UI callback
                    onDeviceFound(
                        deviceId,
                        result.rssi
                    )

                    // NEW: GATT connection preparation
                    onDeviceAddressFound?.invoke(
                        deviceId,
                        address
                    )
                }
            }

            val callback = object : ScanCallback() {

                override fun onScanResult(
                    callbackType: Int,
                    result: ScanResult
                ) {
                    processResult(result)
                }

                override fun onBatchScanResults(
                    results: MutableList<ScanResult>
                ) {

                    Log.d(
                        "PhoneFinderBLE",
                        "Batch results: ${results.size}"
                    )

                    results.forEach {
                        processResult(it)
                    }
                }

                override fun onScanFailed(errorCode: Int) {

                    scanCallback = null

                    val message = when (errorCode) {

                        SCAN_FAILED_ALREADY_STARTED ->
                            "BLE scan already started"

                        SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
                            "BLE scanner registration failed"

                        SCAN_FAILED_FEATURE_UNSUPPORTED ->
                            "BLE scanning unsupported"

                        SCAN_FAILED_INTERNAL_ERROR ->
                            "Internal Bluetooth scanning error"

                        SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES ->
                            "BLE scanning resources unavailable"

                        else ->
                            "BLE scan failed: $errorCode"
                    }

                    Log.e(
                        "PhoneFinderBLE",
                        message
                    )

                    updateStatus(message)

                    mainHandler.post {
                        onError(message)
                    }
                }
            }

            scanCallback = callback

            // Manufacturer payload contains a random 12-byte token, so a fixed
            // manufacturer-data prefix would silently miss most valid beacons.
            // Keep scanning in LOW_POWER mode and validate the manufacturer ID
            // and token length in processResult().
            scanner.startScan(null, settings, callback)

            Log.i("PhoneFinderBLE", "BLE scan started | relayOnly=$relayOnly | mode=${if (relayOnly) "LOW_LATENCY" else "LOW_POWER"}")
            updateStatus("BLE SCANNING STARTED")

        } catch (e: SecurityException) {

            scanCallback = null

            val message = "Bluetooth scan permission missing"

            Log.e(
                "PhoneFinderBLE",
                message,
                e
            )

            onError(message)

        } catch (e: Exception) {

            scanCallback = null

            val message = "Scanner error: ${e.message}"

            Log.e(
                "PhoneFinderBLE",
                message,
                e
            )

            onError(message)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {

        try {

            val scanner =
                bluetoothManager.adapter?.bluetoothLeScanner

            scanCallback?.let { callback ->
                scanner?.stopScan(callback)
            }

            updateStatus("BLE SCANNING STOPPED")

        } catch (e: SecurityException) {

            Log.e(
                "PhoneFinderBLE",
                "Permission missing while stopping scan",
                e
            )

        } catch (e: Exception) {

            Log.e(
                "PhoneFinderBLE",
                "Stop scanning error",
                e
            )

        } finally {

            scanCallback = null
            discoveredDevices.clear()
            nextDeviceNumber = 1
        }
    }

    fun isCurrentlyScanning(): Boolean {
        return scanCallback != null
    }
}