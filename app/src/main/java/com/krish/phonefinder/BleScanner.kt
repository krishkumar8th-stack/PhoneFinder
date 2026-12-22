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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class BleScanner(context: Context) {

    private val appContext = context.applicationContext

    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE)
                as BluetoothManager

    private val serviceUuid = UUID.fromString(
        "7a1f0001-8b2c-4d3e-9f10-123456789abc"
    )

    @Volatile
    private var scanCallback: ScanCallback? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    private val discoveredDevices = ConcurrentHashMap<String, String>()

    private val nextDeviceNumber = AtomicInteger(1)

    // Existing status callback
    var onStatusChanged: ((String) -> Unit)? = null

    var onRelayBeaconFound: ((String, Int) -> Unit)? = null

    // NEW: Device ID + Bluetooth address callback
    var onDeviceAddressFound: ((String, String) -> Unit)? = null

    // Reports every BLE advertiser, not only Phone Finder devices.
    var onNearbyDeviceFound: ((String, String, Int, Boolean) -> Unit)? = null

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
            nextDeviceNumber.set(1)

            val settings = ScanSettings.Builder()
                .setScanMode(
                    ScanSettings.SCAN_MODE_LOW_POWER
                )
                .build()

            fun processResult(result: ScanResult) {

                val manufacturerToken = result.scanRecord?.getManufacturerSpecificData(0xFFFF)
                if (manufacturerToken != null && manufacturerToken.size == 12) {
                    val token = manufacturerToken.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    mainHandler.post { onRelayBeaconFound?.invoke(token, result.rssi) }
                }

                if (relayOnly) return

                val uuids = result.scanRecord?.serviceUuids
                val isOurDevice = uuids?.any { it.uuid == serviceUuid } == true
                val address = result.device.address
                val advertisedName = result.scanRecord?.deviceName
                    ?: runCatching { result.device.name }.getOrNull()
                    ?: "Unknown Bluetooth device"

                mainHandler.post {
                    onNearbyDeviceFound?.invoke(advertisedName, address, result.rssi, isOurDevice)
                }

                Log.d(
                    "PhoneFinderBLE",
                    "RAW DEVICE | RSSI=${result.rssi} | UUIDs=$uuids"
                )

                if (!isOurDevice) return


                val deviceId = discoveredDevices.computeIfAbsent(address) {
                    "Device ${nextDeviceNumber.getAndIncrement()}"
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
                    if (scanCallback !== this) return
                    processResult(result)
                }

                override fun onBatchScanResults(
                    results: MutableList<ScanResult>
                ) {
                    if (scanCallback !== this) return

                    Log.d(
                        "PhoneFinderBLE",
                        "Batch results: ${results.size}"
                    )

                    results.forEach {
                        processResult(it)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    if (scanCallback !== this) return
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
    fun stopScanning(): Boolean {
        var stopped = true
        try {
            val scanner = bluetoothManager.adapter?.bluetoothLeScanner
            scanCallback?.let { callback -> scanner?.stopScan(callback) }
            updateStatus("BLE SCANNING STOPPED")
        } catch (e: SecurityException) {
            stopped = false
            updateStatus("Bluetooth permission missing while stopping scan")
            Log.e("PhoneFinderBLE", "Permission missing while stopping scan", e)
        } catch (e: Exception) {
            stopped = false
            updateStatus("Stop scanning error: ${e.message}")
            Log.e("PhoneFinderBLE", "Stop scanning error", e)
        } finally {
            scanCallback = null
            discoveredDevices.clear()
            nextDeviceNumber.set(1)
        }
        return stopped
    }

    fun isCurrentlyScanning(): Boolean {
        return scanCallback != null
    }
}