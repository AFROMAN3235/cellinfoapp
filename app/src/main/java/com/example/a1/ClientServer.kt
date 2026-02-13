package com.example.a1

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.*
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import org.json.JSONArray
import org.json.JSONObject
import org.zeromq.ZMQ
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class ClientServer : AppCompatActivity() {

    private lateinit var tvLatitude: TextView
    private lateinit var tvLongitude: TextView
    private lateinit var tvAltitude: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvNetworkType: TextView
    private lateinit var tvOperator: TextView
    private lateinit var tvTac: TextView
    private lateinit var tvEarfcn: TextView
    private lateinit var tvPci: TextView
    private lateinit var tvSignal: TextView
    private lateinit var tvLevel: TextView
    private lateinit var btnStartRecord: Button
    private lateinit var btnStopRecord: Button
    private lateinit var btnSendToServer: Button
    private lateinit var btnBack: Button

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var telephonyManager: TelephonyManager

    private var currentLocation: Location? = null
    private var currentCellInfo: CellInfo? = null

    private val recordedData = mutableListOf<JSONObject>()
    private val handler = Handler(Looper.getMainLooper())
    private var isRecording = false
    private val recordRunnable = object : Runnable {
        override fun run() {
            fetchCellInfo()
            fetchLocationAndRecord()
            if (isRecording) handler.postDelayed(this, 1000)
        }
    }

    private val DATA_FILE = "recorded_data.json"
    private val SERVER_ADDRESS = "tcp://172.20.10.2:2222"

    companion object {
        private const val PERMISSION_REQUEST_CODE = 200
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_client_server)

        tvLatitude = findViewById(R.id.tvLatitude)
        tvLongitude = findViewById(R.id.tvLongitude)
        tvAltitude = findViewById(R.id.tvAltitude)
        tvTime = findViewById(R.id.tvTime)
        tvNetworkType = findViewById(R.id.tvNetworkType)
        tvOperator = findViewById(R.id.tvOperator)
        tvTac = findViewById(R.id.tvTac)
        tvEarfcn = findViewById(R.id.tvEarfcn)
        tvPci = findViewById(R.id.tvPci)
        tvSignal = findViewById(R.id.tvSignal)
        tvLevel = findViewById(R.id.tvLevel)
        btnStartRecord = findViewById(R.id.btnStart)
        btnStopRecord = findViewById(R.id.btnStop)
        btnSendToServer = findViewById(R.id.btnSendOnce)
        btnBack = findViewById(R.id.btnBack)



        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager

        btnBack.setOnClickListener { finish() }
        btnStartRecord.setOnClickListener { startRecording() }
        btnStopRecord.setOnClickListener { stopRecording() }
        btnSendToServer.setOnClickListener { sendAllDataToServer() }

        loadDataFromFile()

        if (hasPermissions()) {
            initializeData()
        } else {
            requestPermissions()
        }
    }

    private fun saveDataToFile() {
        try {
            File(filesDir, DATA_FILE).writeText(JSONArray(recordedData).toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadDataFromFile() {
        try {
            File(filesDir, DATA_FILE).takeIf { it.exists() }?.readText()?.let { json ->
                recordedData.clear()
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) recordedData.add(arr.getJSONObject(i))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun hasPermissions(): Boolean {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            ),
            PERMISSION_REQUEST_CODE
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE && hasPermissions()) {
            initializeData()
        } else {
            Toast.makeText(this, "Требуются разрешения!", Toast.LENGTH_LONG).show()
        }
    }

    private fun initializeData() {
        fetchCellInfo()
        updateDisplay()
    }

    private fun isLocationEnabled(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    private fun fetchCellInfo() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            currentCellInfo = null
            return
        }
        val all = telephonyManager.allCellInfo
        currentCellInfo = all?.find { it.isRegistered }
    }

    private fun fetchLocationAndRecord() {
        if (!isLocationEnabled()) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return

        fusedLocationClient.getCurrentLocation(
            com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY,
            null
        ).addOnSuccessListener { loc ->
            if (loc != null) {
                currentLocation = loc
                val record = buildRecord()
                if (record != null) {
                    recordedData.add(record)
                    runOnUiThread { updateDisplay() }
                }
            }
        }
    }

    private fun getTacOrLac(identity: CellIdentity?): String {
        return if (identity is CellIdentityLte) identity.tac.toString()
        else if (identity is CellIdentityGsm) identity.lac.toString()
        else if (identity is CellIdentityWcdma) identity.lac.toString()
        else "—"
    }

    private fun getPciOrBsicOrPsc(identity: CellIdentity?): String {
        return if (identity is CellIdentityLte) identity.pci.toString()
        else if (identity is CellIdentityGsm) identity.bsic.toString()
        else if (identity is CellIdentityWcdma) identity.psc.toString()
        else "—"
    }

    private fun getCi(identity: CellIdentity?): String {
        return if (identity is CellIdentityLte) identity.ci.toString()
        else if (identity is CellIdentityGsm) identity.cid.toString()
        else if (identity is CellIdentityWcdma) identity.cid.toString()
        else "—"
    }

    private fun getEarfcnArfcn(identity: CellIdentity?): String {
        return if (identity is CellIdentityLte) identity.earfcn.toString()
        else if (identity is CellIdentityGsm) identity.arfcn.toString()
        else if (identity is CellIdentityWcdma) identity.uarfcn.toString()
        else "—"
    }

    private fun getNetworkTypeString(cell: CellInfo): String {
        return when (cell) {
            is CellInfoGsm -> "2G (GSM)"
            is CellInfoWcdma -> "3G (WCDMA)"
            is CellInfoLte -> "4G (LTE)"
            else -> "Неизвестно"
        }
    }

    private fun getSignalString(cell: CellInfo, signal: CellSignalStrength?): String {
        if (signal == null) return "—"
        return when (cell) {
            is CellInfoLte -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { // API 26+
                    val lteSignal = signal as? CellSignalStrengthLte
                    lteSignal?.rsrp?.takeIf { it != Int.MAX_VALUE }?.let { "$it dBm (RSRP)" }
                        ?: signal.dbm.takeIf { it != Int.MAX_VALUE }?.let { "$it dBm" } ?: "—"
                } else {
                    signal.dbm.takeIf { it != Int.MAX_VALUE }?.let { "$it dBm" } ?: "—"
                }
            }
            is CellInfoGsm, is CellInfoWcdma -> signal.dbm.takeIf { it != Int.MAX_VALUE }?.let { "$it dBm" } ?: "—"
            else -> "—"
        }
    }

    private fun buildRecord(): JSONObject? {
        val loc = currentLocation ?: return null
        return JSONObject().apply {
            put("latitude", loc.latitude)
            put("longitude", loc.longitude)
            put("altitude", loc.altitude)
            put("timestamp", loc.time)

            val cell = currentCellInfo
            if (cell == null) {
                put("networkType", "none")
                return@apply
            }
            put("networkType", getNetworkTypeString(cell))

            val identity = when (cell) {
                is CellInfoGsm -> cell.cellIdentity
                is CellInfoWcdma -> cell.cellIdentity
                is CellInfoLte -> cell.cellIdentity
                else -> null
            }

            identity?.let {
                put("tac_lac", getTacOrLac(it))
                put("pci_bsic_psc", getPciOrBsicOrPsc(it))
                put("ci", getCi(it))
                put("earfcn_arfcn", getEarfcnArfcn(it))
            }

            val signal = when (cell) {
                is CellInfoGsm -> cell.cellSignalStrength
                is CellInfoWcdma -> cell.cellSignalStrength
                is CellInfoLte -> cell.cellSignalStrength
                else -> null
            }

            put("signal", getSignalString(cell, signal))
        }
    }

    private fun updateDisplay() {
        val loc = currentLocation
        val cell = currentCellInfo
        val identity = when (cell) {
            is CellInfoGsm -> cell.cellIdentity
            is CellInfoWcdma -> cell.cellIdentity
            is CellInfoLte -> cell.cellIdentity
            else -> null
        }

        tvLatitude.text = "Широта: ${loc?.latitude?.let { "%.6f".format(it) } ?: "—"}"
        tvLongitude.text = "Долгота: ${loc?.longitude?.let { "%.6f".format(it) } ?: "—"}"
        tvAltitude.text = "Высота: ${loc?.altitude?.let { "%.1f м".format(it) } ?: "—"}"
        tvTime.text = "Время: ${loc?.time?.let { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(it) } ?: "—"}"
        tvNetworkType.text = "Тип сети: ${cell?.let { getNetworkTypeString(it) } ?: "—"}"
        tvOperator.text = "Оператор: ${telephonyManager.networkOperatorName ?: "—"}"
        tvTac.text = "Зона (TAC): ${identity?.let { getTacOrLac(it) } ?: "—"}"
        tvEarfcn.text = "Канал (EARFCN): ${identity?.let { getEarfcnArfcn(it) } ?: "—"}"
        tvPci.text = "ID соты (PCI): ${identity?.let { getPciOrBsicOrPsc(it) } ?: "—"}"

        val signalStr = cell?.let {
            val sig = when (it) {
                is CellInfoGsm -> it.cellSignalStrength
                is CellInfoWcdma -> it.cellSignalStrength
                is CellInfoLte -> it.cellSignalStrength
                else -> null
            }
            getSignalString(it, sig)
        } ?: "—"
        tvSignal.text = "Сигнал: $signalStr"

        val level = when (cell) {
            is CellInfoLte -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cell.cellSignalStrength.level else -1
            is CellInfoGsm -> cell.cellSignalStrength?.level ?: -1
            is CellInfoWcdma -> cell.cellSignalStrength?.level ?: -1
            else -> -1
        }
        tvLevel.text = "Уровень: ${level.takeIf { it >= 0 } ?: "—"}"
    }

    private fun startRecording() {
        if (isRecording) return
        isRecording = true
        recordedData.clear()
        saveDataToFile()
        btnStartRecord.isEnabled = false
        btnStopRecord.isEnabled = true
        handler.post(recordRunnable)
        Toast.makeText(this, "Запись начата", Toast.LENGTH_SHORT).show()
    }

    private fun stopRecording() {
        isRecording = false
        btnStartRecord.isEnabled = true
        btnStopRecord.isEnabled = false
        handler.removeCallbacks(recordRunnable)
        Toast.makeText(this, "Запись остановлена (${recordedData.size} записей)", Toast.LENGTH_SHORT).show()
    }

    private fun sendAllDataToServer() {
        if (recordedData.isEmpty()) {
            Toast.makeText(this, "Нет данных", Toast.LENGTH_SHORT).show()
            return
        }
        Thread {
            val ctx = ZMQ.context(1)
            val sock = ctx.socket(ZMQ.REQ)
            try {
                sock.connect(SERVER_ADDRESS)
                sock.sendTimeOut = 5000
                sock.receiveTimeOut = 10000
                sock.send(JSONArray(recordedData).toString(), 0)
                val reply = sock.recv(0)
                if (reply != null) {
                    runOnUiThread {
                        recordedData.clear()
                        saveDataToFile()
                        Toast.makeText(this, "Отправлено", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    throw Exception("Нет ответа")
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                sock.close()
                ctx.term()
            }
        }.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopRecording()
        saveDataToFile()
    }
}
