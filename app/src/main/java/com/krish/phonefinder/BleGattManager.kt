package com.krish.phonefinder

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BleGattManager(context: Context) {

    private val appContext = context.applicationContext

    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val adapter = bluetoothManager.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        val SERVICE_UUID: UUID =
            UUID.fromString("7a1f0001-8b2c-4d3e-9f10-123456789abc")

        val CHARACTERISTIC_UUID: UUID =
            UUID.fromString("7a1f0002-8b2c-4d3e-9f10-123456789abc")

        private const val TAG = "PhoneFinderGATT"
        private const val MAX_PACKET_SIZE = 20
        private const val MAX_QUEUE_SIZE = 30
        private const val CONNECTION_TIMEOUT_MS = 15_000L
        private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    @Volatile
    private var gattServer: BluetoothGattServer? = null

    @Volatile
    private var clientGatt: BluetoothGatt? = null

    @Volatile
    private var remoteCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var connectionTimeout: Runnable? = null

    @Volatile
    private var isClientConnected = false

    @Volatile
    private var isServerReady = false

    private val serverPeers = ConcurrentHashMap<String, BluetoothDevice>()
    private val notificationSubscribers = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var notificationsEnabled = false

    private val writeQueue = ArrayDeque<ByteArray>()
    private var writeInProgress = false

    private val queueLock = Any()

    var onStatusChanged: ((String) -> Unit)? = null
    var onMessageReceived: ((String) -> Unit)? = null
    var onLocationReceived: ((Double, Double) -> Unit)? = null
    /** Receives validated relay transport frames; packet validation happens in the relay layer. */
    var onRelayFrameReceived: ((ByteArray) -> Unit)? = null

    // -------------------------------------------------
    // STATUS
    // -------------------------------------------------

    private fun updateStatus(message: String) {
        Log.d(TAG, message)
        mainHandler.post {
            onStatusChanged?.invoke(message)
        }
    }

    fun isServerReady(): Boolean = isServerReady

    // -------------------------------------------------
    // RECEIVE DATA
    // -------------------------------------------------

    private fun receiveMessage(value: ByteArray) {
        // Offline relay transport frames use the PF magic prefix and stay binary.
        if (value.size in 7..MAX_PACKET_SIZE && value[0] == 0x50.toByte() && value[1] == 0x46.toByte()) {
            val frame = value.copyOf()
            mainHandler.post { onRelayFrameReceived?.invoke(frame) }
            return
        }
        // Compact binary location frame: 'P' + signed latitude/longitude E5 integers.
        // This keeps a full-precision coordinate inside the default 20-byte BLE payload.
        if (value.size == 9 && value[0] == 'P'.code.toByte()) {
            val buffer = java.nio.ByteBuffer.wrap(value, 1, 8).order(java.nio.ByteOrder.BIG_ENDIAN)
            val latitude = buffer.int / 100000.0
            val longitude = buffer.int / 100000.0
            if (latitude.isFinite() && longitude.isFinite() &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0
            ) {
                mainHandler.post {
                    onLocationReceived?.invoke(latitude, longitude)
                    updateStatus("LIVE LOCATION RECEIVED")
                }
            } else {
                updateStatus("INVALID LOCATION DATA")
            }
            return
        }

        val message = value.toString(Charsets.UTF_8).trim()

        // Do not write coordinates or arbitrary peer-provided text to logcat.
        Log.d(TAG, "Received BLE payload (" + value.size + " bytes)")

        mainHandler.post {
            if (message.startsWith("L,")) {
                val parts = message.split(",")

                if (parts.size != 3) {
                    updateStatus("INVALID LOCATION PACKET")
                    return@post
                }

                val latitude = parts[1].toDoubleOrNull()
                val longitude = parts[2].toDoubleOrNull()

                if (
                    latitude == null ||
                    longitude == null ||
                    !latitude.isFinite() ||
                    !longitude.isFinite() ||
                    latitude !in -90.0..90.0 ||
                    longitude !in -180.0..180.0
                ) {
                    updateStatus("INVALID LOCATION DATA")
                    return@post
                }

                onLocationReceived?.invoke(latitude, longitude)
                updateStatus("LIVE LOCATION RECEIVED")
            } else {
                onMessageReceived?.invoke(message)
            }
        }
    }

    private fun cancelConnectionTimeout() {
        connectionTimeout?.let(mainHandler::removeCallbacks)
        connectionTimeout = null
    }

    private fun scheduleConnectionTimeout(gatt: BluetoothGatt) {
        cancelConnectionTimeout()
        val timeout = Runnable {
            if (clientGatt === gatt && !notificationsEnabled) {
                connectionTimeout = null
                clientGatt = null
                isClientConnected = false
                remoteCharacteristic = null
                notificationsEnabled = false
                clearWriteQueue()
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
                updateStatus("GATT CONNECTION TIMED OUT")
            }
        }
        connectionTimeout = timeout
        mainHandler.postDelayed(timeout, CONNECTION_TIMEOUT_MS)
    }

    @SuppressLint("MissingPermission")
    private fun failClientConnection(gatt: BluetoothGatt, message: String) {
        cancelConnectionTimeout()
        isClientConnected = false
        notificationsEnabled = false
        remoteCharacteristic = null
        clearWriteQueue()

        if (clientGatt === gatt) {
            clientGatt = null
        }

        updateStatus(message)
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
    }

    // -------------------------------------------------
    // GATT SERVER CALLBACK
    // -------------------------------------------------

    private val serverCallback = object : BluetoothGattServerCallback() {

        override fun onServiceAdded(
            status: Int,
            service: BluetoothGattService
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                isServerReady = true
                updateStatus("GATT SERVER READY")
            } else {
                isServerReady = false
                updateStatus("GATT SERVICE FAILED: $status")
            }
        }

        override fun onConnectionStateChange(
            device: BluetoothDevice,
            status: Int,
            newState: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                serverPeers.remove(device.address)
                notificationSubscribers.remove(device.address)
                updateStatus("GATT SERVER CONNECTION ERROR: $status")
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    serverPeers[device.address] = device
                    updateStatus("GATT SERVER: PHONE CONNECTED")
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    serverPeers.remove(device.address)
                    notificationSubscribers.remove(device.address)
                    updateStatus("GATT SERVER: PHONE DISCONNECTED")
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (characteristic.uuid != CHARACTERISTIC_UUID) {
                if (responseNeeded) {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_FAILURE,
                        offset,
                        null
                    )
                }
                return
            }

            if (preparedWrite || offset != 0) {
                if (responseNeeded) {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,
                        offset,
                        null
                    )
                }
                return
            }

            if (value.size > MAX_PACKET_SIZE) {
                if (responseNeeded) {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH,
                        offset,
                        null
                    )
                }
                return
            }

            if (responseNeeded) {
                gattServer?.sendResponse(
                    device,
                    requestId,
                    BluetoothGatt.GATT_SUCCESS,
                    offset,
                    null
                )
            }

            // A characteristic write confirms the peer connection.
            serverPeers[device.address] = device
            receiveMessage(value)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (descriptor.uuid != CCCD_UUID || preparedWrite || offset != 0) {
                if (responseNeeded) gattServer?.sendResponse(
                    device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null
                )
                return
            }

            when {
                value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ->
                    notificationSubscribers.add(device.address)
                value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE) ->
                    notificationSubscribers.remove(device.address)
                else -> {
                    if (responseNeeded) gattServer?.sendResponse(
                        device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null
                    )
                    return
                }
            }

            if (responseNeeded) gattServer?.sendResponse(
                device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null
            )
            updateStatus("GATT SERVER PEER SUBSCRIBED")
        }
    }

    // -------------------------------------------------
    // GATT CLIENT CALLBACK
    // -------------------------------------------------

    private val clientCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(
            gatt: BluetoothGatt,
            status: Int,
            newState: Int
        ) {
            if (clientGatt !== gatt) {
                runCatching { gatt.close() }
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                cancelConnectionTimeout()
                isClientConnected = false
                notificationsEnabled = false
                remoteCharacteristic = null
                clearWriteQueue()

                updateStatus("GATT CLIENT CONNECTION FAILED: $status")

                if (clientGatt === gatt) {
                    clientGatt = null
                }

                gatt.close()
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Keep the deadline active until service discovery and CCCD
                    // notification setup both finish; link-up alone is not ready.
                    isClientConnected = true
                    notificationsEnabled = false
                    updateStatus("GATT CLIENT CONNECTED")

                    val started = gatt.discoverServices()
                    if (!started) {
                        updateStatus("SERVICE DISCOVERY COULD NOT START")
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    cancelConnectionTimeout()
                    isClientConnected = false
                    notificationsEnabled = false
                    remoteCharacteristic = null
                    clearWriteQueue()

                    updateStatus("GATT CLIENT DISCONNECTED")

                    if (clientGatt === gatt) {
                        clientGatt = null
                    }

                    gatt.close()
                }
            }
        }

        override fun onServicesDiscovered(
            gatt: BluetoothGatt,
            status: Int
        ) {
            if (gatt !== clientGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failClientConnection(
                    gatt,
                    "GATT SERVICE DISCOVERY FAILED: $status"
                )
                return
            }

            val service = gatt.getService(SERVICE_UUID)

            if (service == null) {
                failClientConnection(gatt, "PHONE FINDER SERVICE NOT FOUND")
                return
            }

            val characteristic =
                service.getCharacteristic(CHARACTERISTIC_UUID)

            if (characteristic == null) {
                failClientConnection(
                    gatt,
                    "PHONE FINDER CHARACTERISTIC NOT FOUND"
                )
                return
            }

            val canWrite = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
            val canNotify = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
            val cccd = characteristic.getDescriptor(CCCD_UUID)
            if (!canWrite || !canNotify || cccd == null) {
                failClientConnection(gatt, "REMOTE CHARACTERISTIC MISSING WRITE/NOTIFY")
                return
            }

            remoteCharacteristic = characteristic
            notificationsEnabled = false
            if (!gatt.setCharacteristicNotification(characteristic, true)) {
                failClientConnection(gatt, "NOTIFICATION SETUP FAILED")
                return
            }

            val descriptorStarted = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(cccd)
            }
            if (!descriptorStarted) failClientConnection(gatt, "CCCD SUBSCRIPTION FAILED")
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (gatt !== clientGatt || descriptor.uuid != CCCD_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failClientConnection(gatt, "CCCD WRITE FAILED: $status")
                return
            }
            cancelConnectionTimeout()
            notificationsEnabled = true
            updateStatus("GATT READY: DATA EXCHANGE AVAILABLE")
            sendNextPacket()
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (gatt === clientGatt && characteristic.uuid == CHARACTERISTIC_UUID) {
                characteristic.value?.let(::receiveMessage)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt === clientGatt && characteristic.uuid == CHARACTERISTIC_UUID) receiveMessage(value)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (gatt !== clientGatt || characteristic.uuid != CHARACTERISTIC_UUID) return
            synchronized(queueLock) {
                writeInProgress = false
                if (writeQueue.isNotEmpty()) {
                    writeQueue.removeFirst()
                }
            }

            if (status == BluetoothGatt.GATT_SUCCESS) {
                updateStatus("DATA SENT SUCCESSFULLY")
            } else {
                updateStatus("DATA SEND FAILED: $status")
            }

            sendNextPacket()
        }
    }

    // -------------------------------------------------
    // START SERVER
    // -------------------------------------------------

    @SuppressLint("MissingPermission")
    fun startServer(): Boolean {
        try {
            if (!adapter.isEnabled) {
                updateStatus("BLUETOOTH IS OFF")
                return false
            }

            if (gattServer != null) {
                updateStatus(
                    if (isServerReady) "GATT SERVER READY"
                    else "GATT SERVER STARTING"
                )
                return true
            }

            val server = bluetoothManager.openGattServer(
                appContext,
                serverCallback
            )

            if (server == null) {
                updateStatus("GATT SERVER COULD NOT OPEN")
                return false
            }

            val service = BluetoothGattService(
                SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val characteristic = BluetoothGattCharacteristic(
                CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED or
                    BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
            )
            characteristic.addDescriptor(
                BluetoothGattDescriptor(
                    CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
                )
            )

            service.addCharacteristic(characteristic)
            gattServer = server
            isServerReady = false

            if (!server.addService(service)) {
                server.close()
                gattServer = null
                updateStatus("GATT SERVICE REGISTRATION FAILED")
                return false
            }

            updateStatus("GATT SERVER STARTING")
            return true

        } catch (e: Exception) {
            updateStatus("GATT SERVER ERROR: ${e.message}")
            return false
        }
    }

    // -------------------------------------------------
    // CONNECT TO DEVICE
    // -------------------------------------------------

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String): Boolean {
        try {
            if (!adapter.isEnabled) {
                updateStatus("BLUETOOTH IS OFF")
                return false
            }

            cancelConnectionTimeout()
            if (clientGatt != null) {
                clientGatt?.disconnect()
                clientGatt?.close()
            }

            clientGatt = null
            remoteCharacteristic = null
            isClientConnected = false
            notificationsEnabled = false
            clearWriteQueue()

            val device = adapter.getRemoteDevice(address)

            updateStatus("CONNECTING TO PHONE...")

            val gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(
                    appContext,
                    false,
                    clientCallback,
                    BluetoothDevice.TRANSPORT_LE
                )
            } else {
                @Suppress("DEPRECATION")
                device.connectGatt(
                    appContext,
                    false,
                    clientCallback
                )
            }

            if (gatt == null) {
                updateStatus("GATT CONNECTION COULD NOT START")
                return false
            }

            clientGatt = gatt
            scheduleConnectionTimeout(gatt)
            return true

        } catch (e: Exception) {
            updateStatus("CONNECTION ERROR: ${e.message}")
            return false
        }
    }

    /**
     * Sends one already-fragmented offline relay frame over active GATT links.
     * Frames are limited to the legacy 20-byte ATT payload.
     */
    @SuppressLint("MissingPermission")
    fun sendRelayFrame(frame: ByteArray): Boolean {
        if (frame.size !in 7..MAX_PACKET_SIZE ||
            frame[0] != 0x50.toByte() || frame[1] != 0x46.toByte()
        ) {
            updateStatus("INVALID RELAY FRAME")
            return false
        }

        var sent = false
        if (isClientConnected && remoteCharacteristic != null) {
            sent = writeData(frame) || sent
        }

        val server = gattServer
        val characteristic = server?.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID)
        if (server != null && characteristic != null) {
            notificationSubscribers.toList().forEach { address ->
                val peer = serverPeers[address] ?: return@forEach
                try {
                    val started = if (Build.VERSION.SDK_INT >= 33) {
                        server.notifyCharacteristicChanged(peer, characteristic, false, frame) ==
                            android.bluetooth.BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        characteristic.value = frame
                        @Suppress("DEPRECATION")
                        server.notifyCharacteristicChanged(peer, characteristic, false)
                    }
                    if (started) sent = true
                } catch (error: Exception) {
                    updateStatus("RELAY NOTIFICATION ERROR: ${error.message}")
                }
            }
        }
        return sent
    }

    // -------------------------------------------------
    // SEND MESSAGE
    // -------------------------------------------------

    fun sendMessage(message: String): Boolean {
        val data = message.toByteArray(Charsets.UTF_8)

        if (data.isEmpty() || data.size > MAX_PACKET_SIZE) {
            updateStatus("MESSAGE TOO LARGE OR EMPTY")
            return false
        }

        return writeData(data)
    }

    // -------------------------------------------------
    // SEND LOCATION
    // -------------------------------------------------

    fun sendLocation(
        latitude: Double,
        longitude: Double
    ): Boolean {
        if (
            !latitude.isFinite() ||
            !longitude.isFinite() ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            updateStatus("INVALID LOCATION")
            return false
        }

        // Encode coordinates as two signed E5 integers to avoid text packets
        // exceeding the default ATT payload size on BLE devices.
        val data = java.nio.ByteBuffer.allocate(9)
            .order(java.nio.ByteOrder.BIG_ENDIAN)
            .put('P'.code.toByte())
            .putInt((latitude * 100000.0).toInt())
            .putInt((longitude * 100000.0).toInt())
            .array()

        var sent = false
        if (isClientConnected && remoteCharacteristic != null) {
            sent = writeData(data) || sent
        }

        val server = gattServer
        val characteristic = server?.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID)
        if (server != null && characteristic != null) {
            notificationSubscribers.toList().forEach { address ->
                val peer = serverPeers[address] ?: return@forEach
                try {
                    val started = if (Build.VERSION.SDK_INT >= 33) {
                        server.notifyCharacteristicChanged(peer, characteristic, false, data) == android.bluetooth.BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        characteristic.value = data
                        @Suppress("DEPRECATION")
                        server.notifyCharacteristicChanged(peer, characteristic, false)
                    }
                    if (started) sent = true else updateStatus("LOCATION NOTIFICATION FAILED")
                } catch (e: Exception) {
                    updateStatus("LOCATION NOTIFICATION ERROR: ${e.message}")
                }
            }
        }
        if (!sent) updateStatus("NO ACTIVE BLE DATA CHANNEL")
        return sent
    }

    // -------------------------------------------------
    // WRITE QUEUE
    // -------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun writeData(data: ByteArray): Boolean {
        if (clientGatt == null) {
            updateStatus("PHONE NOT CONNECTED")
            return false
        }

        if (data.isEmpty() || data.size > MAX_PACKET_SIZE) {
            updateStatus("INVALID PACKET SIZE")
            return false
        }

        synchronized(queueLock) {
            if (writeQueue.size >= MAX_QUEUE_SIZE) {
                updateStatus("SEND QUEUE FULL")
                return false
            }

            writeQueue.addLast(data.copyOf())
        }

        sendNextPacket()
        return true
    }

    @SuppressLint("MissingPermission")
    private fun sendNextPacket() {
        val gatt: BluetoothGatt
        val characteristic: BluetoothGattCharacteristic
        val data: ByteArray

        synchronized(queueLock) {
            if (writeInProgress || writeQueue.isEmpty()) return

            gatt = clientGatt ?: return
            characteristic = remoteCharacteristic ?: return

            if (!isClientConnected || !notificationsEnabled) return

            data = writeQueue.peekFirst()
            writeInProgress = true
        }

        try {
            val started: Boolean

            if (Build.VERSION.SDK_INT >= 33) {
                val result = gatt.writeCharacteristic(
                    characteristic,
                    data,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                )

                started = result == BluetoothGatt.GATT_SUCCESS

                if (!started) {
                    updateStatus("WRITE FAILED: $result")
                }
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType =
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

                @Suppress("DEPRECATION")
                val prepared = characteristic.setValue(data)

                if (!prepared) {
                    started = false
                    updateStatus("DATA PREPARATION FAILED")
                } else {
                    @Suppress("DEPRECATION")
                    started = gatt.writeCharacteristic(characteristic)

                    if (!started) {
                        updateStatus("WRITE REQUEST FAILED")
                    }
                }
            }

            if (!started) {
                synchronized(queueLock) {
                    writeInProgress = false
                    if (writeQueue.isNotEmpty()) {
                        writeQueue.removeFirst()
                    }
                }

                mainHandler.postDelayed({
                    sendNextPacket()
                }, 200)
            } else {
                updateStatus("SENDING DATA...")
            }

        } catch (e: Exception) {
            synchronized(queueLock) {
                writeInProgress = false
                if (writeQueue.isNotEmpty()) {
                    writeQueue.removeFirst()
                }
            }

            updateStatus("SEND ERROR: ${e.message}")

            mainHandler.postDelayed({
                sendNextPacket()
            }, 200)
        }
    }

    private fun clearWriteQueue() {
        synchronized(queueLock) {
            writeQueue.clear()
            writeInProgress = false
        }
    }

    // -------------------------------------------------
    // CONNECTION STATUS
    // -------------------------------------------------

    // True on either side of the BLE link: GATT client or GATT server.
    // Keep isConnected() client-only because sendLocation() writes through
    // the client GATT; the server side receives data instead.
    fun hasAnyConnection(): Boolean {
        return (isClientConnected && remoteCharacteristic != null) || serverPeers.isNotEmpty()
    }

    fun isDeviceConnected(address: String): Boolean {
        return address.isNotBlank() && (
            (clientGatt?.device?.address == address && isClientConnected) || serverPeers.containsKey(address)
        )
    }

    fun isConnected(): Boolean {
        return isClientConnected && remoteCharacteristic != null
    }

    // Keep connected peers visible even when they disappear from scan results.
    fun connectedDeviceAddresses(): List<String> {
        val addresses = linkedSetOf<String>()
        addresses.addAll(serverPeers.keys)
        runCatching {
            if (isClientConnected) clientGatt?.device?.address?.let(addresses::add)
        }
        return addresses.toList()
    }

    // -------------------------------------------------
    // DISCONNECT
    // -------------------------------------------------

    @SuppressLint("MissingPermission")
    fun disconnect() {
        try {
            cancelConnectionTimeout()
            val gatt = clientGatt

            clientGatt = null
            remoteCharacteristic = null
            isClientConnected = false
            notificationsEnabled = false

            clearWriteQueue()

            gatt?.disconnect()
            gatt?.close()

            updateStatus("GATT CLIENT CLOSED")

        } catch (e: Exception) {
            updateStatus("DISCONNECT ERROR: ${e.message}")
        }
    }

    // -------------------------------------------------
    // STOP SERVER
    // -------------------------------------------------

    @SuppressLint("MissingPermission")
    fun stopServer() {
        try {
            gattServer?.close()
            gattServer = null
            isServerReady = false
            serverPeers.clear()
            notificationSubscribers.clear()

            updateStatus("GATT SERVER STOPPED")

        } catch (e: Exception) {
            updateStatus("SERVER STOP ERROR: ${e.message}")
        }
    }

    // -------------------------------------------------
    // CLEANUP
    // -------------------------------------------------

    fun cleanup() {
        disconnect()
        stopServer()
    }
}