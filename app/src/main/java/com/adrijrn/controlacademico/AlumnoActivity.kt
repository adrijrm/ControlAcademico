package com.adrijrn.controlacademico

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FirebaseFirestore
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.journeyapps.barcodescanner.BarcodeEncoder

class AlumnoActivity : AppCompatActivity() {

    private lateinit var db: FirebaseFirestore
    private lateinit var prefs: SharedPreferences
    private lateinit var uid: String

    // Views
    private lateinit var tvNombre: TextView
    private lateinit var btnVerHorario: Button
    private lateinit var btnVerCalificaciones: Button
    private lateinit var btnGenerarQR: Button
    private lateinit var spinnerMaterias: Spinner
    private lateinit var imgQR: ImageView
    private lateinit var rvLista: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var btnCerrarSesion: Button

    // Datos
    private val materiasList = mutableListOf<Pair<String, String>>() // <id, nombre>
    private var seccionActual = "" // "horario" | "calificaciones" | "qr"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alumno)

        db    = FirebaseFirestore.getInstance()
        prefs = getSharedPreferences("session", MODE_PRIVATE)
        uid   = prefs.getString("uid", "") ?: ""

        initViews()
        cargarDatosAlumno()
        setupListeners()
    }

    private fun initViews() {
        tvNombre             = findViewById(R.id.tvNombre)
        btnVerHorario        = findViewById(R.id.btnVerHorario)
        btnVerCalificaciones = findViewById(R.id.btnVerCalificaciones)
        btnGenerarQR         = findViewById(R.id.btnGenerarQR)
        spinnerMaterias      = findViewById(R.id.spinnerMaterias)
        imgQR                = findViewById(R.id.imgQR)
        rvLista              = findViewById(R.id.rvLista)
        progressBar          = findViewById(R.id.progressBar)
        tvEmpty              = findViewById(R.id.tvEmpty)
        btnCerrarSesion      = findViewById(R.id.btnCerrarSesion)

        rvLista.layoutManager = LinearLayoutManager(this)
    }

    private fun cargarDatosAlumno() {
        showLoading(true)
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                val nombre = doc.getString("nombre") ?: "Alumno"
                tvNombre.text = "Hola, $nombre"
                cargarMaterias()
            }
    }

    // Carga todas las materias donde este alumno está inscrito
    private fun cargarMaterias() {
        db.collection("materias")
            .get()
            .addOnSuccessListener { result ->
                materiasList.clear()
                val pendientes = result.documents.size
                if (pendientes == 0) {
                    showLoading(false)
                    return@addOnSuccessListener
                }
                var completados = 0
                for (doc in result.documents) {
                    val materiaId = doc.id
                    doc.reference.collection("alumnos").document(uid).get()
                        .addOnSuccessListener { alumnoDoc ->
                            if (alumnoDoc.exists()) {
                                val nombre = doc.getString("nombre") ?: materiaId
                                materiasList.add(Pair(materiaId, nombre))
                            }
                            completados++
                            if (completados == pendientes) {
                                showLoading(false)
                                actualizarSpinner()
                            }
                        }
                        .addOnFailureListener {
                            completados++
                            if (completados == pendientes) {
                                showLoading(false)
                                actualizarSpinner()
                            }
                        }
                }
            }
            .addOnFailureListener { showLoading(false) }
    }

    private fun actualizarSpinner() {
        val nombres = materiasList.map { it.second }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, nombres)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerMaterias.adapter = adapter
    }

    private fun setupListeners() {
        btnVerHorario.setOnClickListener {
            seccionActual = "horario"
            mostrarSeccion()
            cargarHorario()
        }

        btnVerCalificaciones.setOnClickListener {
            seccionActual = "calificaciones"
            mostrarSeccion()
            cargarCalificaciones()
        }

        btnGenerarQR.setOnClickListener {
            seccionActual = "qr"
            mostrarSeccion()
            generarQR()
        }

        btnCerrarSesion.setOnClickListener {
            prefs.edit().clear().apply()
            startActivity(Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
        }
    }

    // Muestra u oculta secciones según la seleccionada
    private fun mostrarSeccion() {
        imgQR.visibility        = if (seccionActual == "qr") View.VISIBLE else View.GONE
        spinnerMaterias.visibility = if (seccionActual == "qr") View.VISIBLE else View.GONE
        rvLista.visibility      = if (seccionActual != "qr") View.VISIBLE else View.GONE
        tvEmpty.visibility      = View.GONE
    }

    // ── HORARIO ──────────────────────────────────────────────────────────────
    private fun cargarHorario() {
        if (materiasList.isEmpty()) {
            mostrarVacio("No tienes materias asignadas")
            return
        }
        showLoading(true)
        val items = mutableListOf<String>()
        var completados = 0
        for ((id, _) in materiasList) {
            db.collection("materias").document(id).get()
                .addOnSuccessListener { doc ->
                    val nombre  = doc.getString("nombre")  ?: "Sin nombre"
                    val horario = doc.getString("horario") ?: "Sin horario"
                    items.add("$nombre\n$horario")
                    completados++
                    if (completados == materiasList.size) {
                        showLoading(false)
                        rvLista.adapter = TextoAdapter(items)
                    }
                }
                .addOnFailureListener {
                    completados++
                    if (completados == materiasList.size) {
                        showLoading(false)
                        rvLista.adapter = TextoAdapter(items)
                    }
                }
        }
    }

    // ── CALIFICACIONES ───────────────────────────────────────────────────────
    private fun cargarCalificaciones() {
        if (materiasList.isEmpty()) {
            mostrarVacio("No tienes materias asignadas")
            return
        }
        showLoading(true)
        val items = mutableListOf<String>()
        var completados = 0
        for ((materiaId, materiaNombre) in materiasList) {
            db.collection("materias").document(materiaId)
                .collection("alumnos").document(uid).get()
                .addOnSuccessListener { doc ->
                    val calificacion = doc.getDouble("calificacion") ?: 0.0
                    val asistencias  = doc.getLong("asistencias")    ?: 0L
                    items.add("$materiaNombre\nCalificación: $calificacion   Asistencias: $asistencias")
                    completados++
                    if (completados == materiasList.size) {
                        showLoading(false)
                        rvLista.adapter = TextoAdapter(items)
                    }
                }
                .addOnFailureListener {
                    completados++
                    if (completados == materiasList.size) {
                        showLoading(false)
                        rvLista.adapter = TextoAdapter(items)
                    }
                }
        }
    }

    // ── QR ───────────────────────────────────────────────────────────────────
    private fun generarQR() {
        val index = spinnerMaterias.selectedItemPosition
        if (index < 0 || materiasList.isEmpty()) {
            Toast.makeText(this, "Selecciona una materia", Toast.LENGTH_SHORT).show()
            return
        }
        val materiaId = materiasList[index].first

        // El contenido del QR: UID del alumno + ID de materia + timestamp
        val contenido = "alumno=$uid|materia=$materiaId|ts=${System.currentTimeMillis()}"

        try {
            val writer  = MultiFormatWriter()
            val matrix  = writer.encode(contenido, BarcodeFormat.QR_CODE, 600, 600)
            val encoder = BarcodeEncoder()
            val bitmap: Bitmap = encoder.createBitmap(matrix)
            imgQR.setImageBitmap(bitmap)
            imgQR.visibility = View.VISIBLE
        } catch (e: Exception) {
            Toast.makeText(this, "Error al generar QR: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ── HELPERS ──────────────────────────────────────────────────────────────
    private fun mostrarVacio(mensaje: String) {
        rvLista.visibility = View.GONE
        tvEmpty.text       = mensaje
        tvEmpty.visibility = View.VISIBLE
    }

    private fun showLoading(show: Boolean) {
        progressBar.visibility = if (show) View.VISIBLE else View.GONE
    }
}

// ── Adapter simple para listas de texto ──────────────────────────────────────
class TextoAdapter(private val items: List<String>) :
    RecyclerView.Adapter<TextoAdapter.VH>() {

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val tv = TextView(parent.context).apply {
            setPadding(32, 28, 32, 28)
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1A1A2E"))
            setBackgroundResource(android.R.drawable.list_selector_background)
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            )
        }
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.tv.text = items[position]
    }

    override fun getItemCount() = items.size
}
