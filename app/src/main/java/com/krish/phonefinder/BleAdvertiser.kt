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
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val serviceUuid = UUID.fromString("7a1f0001-8b2c-4d3e-9f10-123456789abc")
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var activeAdvertiser: BluetoothLeAdvertiser? = null

    @Volatile
    private var activeCallback: AdvertiseCallback? = null

    @Volatile
    private var callbackGeneration = 0L

    @Volatile
    private var isStarting = false

    @Volatile
    private var isAdvertising = false

    var onStatusChanged: ((String) -> Unit)? = null

    private fun updateStatus(message: String) {
        Log.d("PhoneFinderBLE", message)
        mainHandler.post { onStatusChanged?.invoke(message) }
    }

    @SuppressLint("MissingPermission")
    fun startAdvertising(): Boolean = startAdvertisingPayload(null)

    @SuppressLint("MissingPermission")
    fun startAdvertising(beaconToken: String): Boolean {
        val tokenBytes = runCatching {
            require(beaconToken.length == 24 && beaconToken.all { it in "0123456789abcdefABCDEF" })
            ByteArray(12) { index -> beaconToken.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        }.getOrElse {
            updateStatus("Invalid relay beacon token")
            return false
        }
        return startAdvertisingPayload(tokenBytes)
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertisingPayload(tokenBytes: ByteArray?): Boolean {
        // 0xFFFF is reserved for internal/testing use. Never transmit the
        // current relay token format from a release build until Phone Finder
        // has an assigned Bluetooth SIG Company Identifier.
        if (tokenBytes != null && !BuildConfig.DEBUG) {
            updateStatus("Community Relay advertising is disabled in release builds until a Bluetooth SIG Company Identifier is assigned")
            return false
        }
        if (isAdvertising || isStarting) {
            updateStatus("Advertising already active or starting")
            return true
        }
        try {
            val adapter: BluetoothAdapter? = bluetoothManager.adapter
            if (adapter == null) { updateStatus("Bluetooth adapter unavailable"); return false }
            if (!adapter.isEnabled) { updateStatus("Bluetooth is OFF"); return false }
            val advertiser = adapter.bluetoothLeAdvertiser
            if (advertiser == null) { updateStatus("BLE advertising not supported"); return false }

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
                .setConnectable(tokenBytes == null)
                .setTimeout(0)
                .build()

            val dataBuilder = AdvertiseData.Builder().setIncludeDeviceName(false)
            if (tokenBytes == null) {
                dataBuilder.addServiceUuid(ParcelUuid(serviceUuid))
            } else {
                // 0xFFFF is reserved for internal/testing manufacturer data.
                // Replace with an assigned Bluetooth SIG company ID before public release.
                dataBuilder.addManufacturerData(0xFFFF, tokenBytes)
            }

            val generation = ++callbackGeneration
            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    if (generation != callbackGeneration) return
                    isStarting = false
                    isAdvertising = true
                    updateStatus("BLE ADVERTISING STARTED SUCCESSFULLY")
                }

                override fun onStartFailure(errorCode: Int) {
                    if (generation != callbackGeneration) return
                    isStarting = false
                    isAdvertising = false
                    activeAdvertiser = null
                    activeCallback = null
                    val message = when (errorCode) {
                        ADVERTISE_FAILED_ALREADY_STARTED -> "Advertising already started"
                        ADVERTISE_FAILED_DATA_TOO_LARGE -> "Advertising data too large"
                        ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "BLE advertising unsupported"
                        ADVERTISE_FAILED_INTERNAL_ERROR -> "Internal Bluetooth error"
                        ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "Too many advertisers"
                        else -> "Unknown advertising error"
                    }
                    updateStatus("ADVERTISING FAILED: $message (Code: $errorCode)")
                }
            }

            activeAdvertiser = advertiser
            activeCallback = callback
            isStarting = true
            advertiser.startAdvertising(settings, dataBuilder.build(), callback)
            updateStatus("Advertising request submitted")
            return true
        } catch (e: SecurityException) {
            callbackGeneration++
            isStarting = false
            isAdvertising = false
            activeAdvertiser = null
            activeCallback = null
            updateStatus("Bluetooth permission missing")
            Log.e("PhoneFinderBLE", "Permission error", e)
            return false
        } catch (e: Exception) {
            callbackGeneration++
            isStarting = false
            isAdvertising = false
            activeAdvertiser = null
            activeCallback = null
            updateStatus("Advertising error: ${e.message}")
            Log.e("PhoneFinderBLE", "Advertising error", e)
            return false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising(): Boolean {
        val advertiser = activeAdvertiser
        val callback = activeCallback
        callbackGeneration++
        activeAdvertiser = null
        activeCallback = null
        var stopped = true
        try {
            if (advertiser != null && callback != null) {
                advertiser.stopAdvertising(callback)
            }
            updateStatus("BLE ADVERTISING STOPPED")
        } catch (e: SecurityException) {
            stopped = false
            updateStatus("Bluetooth permission missing while stopping")
            Log.e("PhoneFinderBLE", "Stop permission error", e)
        } catch (e: Exception) {
            stopped = false
            updateStatus("Advertising stop error: ${e.message}")
            Log.e("PhoneFinderBLE", "Stop advertising error", e)
        } finally {
            isAdvertising = false
            isStarting = false
        }
        return stopped
    }

    fun isCurrentlyAdvertising(): Boolean = isAdvertising
}
