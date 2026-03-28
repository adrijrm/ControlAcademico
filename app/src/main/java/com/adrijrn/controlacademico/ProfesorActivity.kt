package com.adrijrn.controlacademico

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FirebaseFirestore
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanIntentResult
import com.journeyapps.barcodescanner.ScanOptions

class ProfesorActivity : AppCompatActivity() {

    private lateinit var db: FirebaseFirestore
    private lateinit var prefs: SharedPreferences
    private lateinit var uid: String

    private lateinit var tvNombre: TextView
    private lateinit var btnHorario: Button
    private lateinit var btnEscanearQR: Button
    private lateinit var btnCalificaciones: Button
    private lateinit var spinnerMaterias: Spinner
    private lateinit var rvLista: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var btnCerrarSesion: Button

    private val materiasList = mutableListOf<Pair<String, String>>() // <id, nombre>

    // Lanzador del escáner QR
    private val qrLauncher = registerForActivityResult(ScanContract()) { result: ScanIntentResult ->
        if (result.contents != null) {
            procesarQR(result.contents)
        } else {
            Toast.makeText(this, "Escaneo cancelado", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profesor)

        db    = FirebaseFirestore.getInstance()
        prefs = getSharedPreferences("session", MODE_PRIVATE)
        uid   = prefs.getString("uid", "") ?: ""

        initViews()
        cargarDatosProfesor()
        setupListeners()
    }

    private fun initViews() {
        tvNombre         = findViewById(R.id.tvNombre)
        btnHorario       = findViewById(R.id.btnHorario)
        btnEscanearQR    = findViewById(R.id.btnEscanearQR)
        btnCalificaciones= findViewById(R.id.btnCalificaciones)
        spinnerMaterias  = findViewById(R.id.spinnerMaterias)
        rvLista          = findViewById(R.id.rvLista)
        progressBar      = findViewById(R.id.progressBar)
        tvEmpty          = findViewById(R.id.tvEmpty)
        btnCerrarSesion  = findViewById(R.id.btnCerrarSesion)

        rvLista.layoutManager = LinearLayoutManager(this)
    }

    private fun cargarDatosProfesor() {
        showLoading(true)
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                val nombre = doc.getString("nombre") ?: "Profesor"
                tvNombre.text = "Hola, $nombre"
                cargarMaterias()
            }
    }

    // Carga solo las materias asignadas a este profesor
    private fun cargarMaterias() {
        db.collection("materias")
            .whereEqualTo("profesorId", uid)
            .get()
            .addOnSuccessListener { result ->
                materiasList.clear()
                for (doc in result.documents) {
                    val nombre = doc.getString("nombre") ?: doc.id
                    materiasList.add(Pair(doc.id, nombre))
                }
                showLoading(false)
                actualizarSpinner()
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
        btnHorario.setOnClickListener { cargarHorario() }
        btnCalificaciones.setOnClickListener { mostrarAlumnosParaCalificar() }
        btnEscanearQR.setOnClickListener { iniciarEscaneo() }

        btnCerrarSesion.setOnClickListener {
            prefs.edit().clear().apply()
            startActivity(Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
        }
    }

    // ── HORARIO ──────────────────────────────────────────────────────────────
    private fun cargarHorario() {
        if (materiasList.isEmpty()) { mostrarVacio("No tienes materias asignadas"); return }
        showLoading(true)
        rvLista.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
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

    // ── ESCANEO QR ───────────────────────────────────────────────────────────
    private fun iniciarEscaneo() {
        if (materiasList.isEmpty()) {
            Toast.makeText(this, "No tienes materias asignadas", Toast.LENGTH_SHORT).show()
            return
        }
        val options = ScanOptions().apply {
            setPrompt("Apunta al QR del alumno")
            setBeepEnabled(true)
            setOrientationLocked(true)
        }
        qrLauncher.launch(options)
    }

    // Procesa el contenido del QR: "alumno=UID|materia=ID|ts=TIMESTAMP"
    private fun procesarQR(contenido: String) {
        val partes = contenido.split("|").associate {
            val kv = it.split("=")
            if (kv.size == 2) kv[0] to kv[1] else "" to ""
        }
        val alumnoId  = partes["alumno"]  ?: run { Toast.makeText(this, "QR inválido", Toast.LENGTH_SHORT).show(); return }
        val materiaId = partes["materia"] ?: run { Toast.makeText(this, "QR inválido", Toast.LENGTH_SHORT).show(); return }

        // Verificar que la materia pertenece a este profesor
        if (materiasList.none { it.first == materiaId }) {
            Toast.makeText(this, "Este QR no corresponde a tus materias", Toast.LENGTH_LONG).show()
            return
        }

        registrarAsistencia(alumnoId, materiaId)
    }

    private fun registrarAsistencia(alumnoId: String, materiaId: String) {
        showLoading(true)

        // 1. Guardar registro en colección "asistencias"
        val asistenciaData = mapOf(
            "alumnoId"  to alumnoId,
            "materiaId" to materiaId,
            "fecha"     to com.google.firebase.Timestamp.now()
        )
        db.collection("asistencias").add(asistenciaData)

        // 2. Incrementar contador en materia > alumnos > {alumnoId}
        val alumnoRef = db.collection("materias")
            .document(materiaId)
            .collection("alumnos")
            .document(alumnoId)

        db.runTransaction { transaction ->
            val snapshot = transaction.get(alumnoRef)
            val actual = snapshot.getLong("asistencias") ?: 0L
            transaction.update(alumnoRef, "asistencias", actual + 1)
        }.addOnSuccessListener {
            showLoading(false)
            Toast.makeText(this, "Asistencia registrada", Toast.LENGTH_SHORT).show()
        }.addOnFailureListener { e ->
            showLoading(false)
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ── CALIFICACIONES ───────────────────────────────────────────────────────
    private fun mostrarAlumnosParaCalificar() {
        val index = spinnerMaterias.selectedItemPosition
        if (index < 0 || materiasList.isEmpty()) {
            Toast.makeText(this, "Selecciona una materia", Toast.LENGTH_SHORT).show()
            return
        }
        val (materiaId, materiaNombre) = materiasList[index]
        showLoading(true)
        rvLista.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE

        db.collection("materias").document(materiaId)
            .collection("alumnos").get()
            .addOnSuccessListener { result ->
                showLoading(false)
                if (result.isEmpty) {
                    mostrarVacio("No hay alumnos en $materiaNombre")
                    return@addOnSuccessListener
                }

                // Adapter especial con campo editable de calificación
                val alumnosIds = result.documents.map { it.id }
                val calificaciones = result.documents.associate {
                    it.id to (it.getDouble("calificacion") ?: 0.0)
                }
                rvLista.adapter = CalificacionAdapter(
                    alumnosIds = alumnosIds,
                    calificaciones = calificaciones.toMutableMap(),
                    materiaId = materiaId,
                    db = db,
                    context = this
                )
            }
            .addOnFailureListener { showLoading(false) }
    }

    private fun mostrarVacio(msg: String) {
        rvLista.visibility = View.GONE
        tvEmpty.text       = msg
        tvEmpty.visibility = View.VISIBLE
    }

    private fun showLoading(show: Boolean) {
        progressBar.visibility = if (show) View.VISIBLE else View.GONE
    }
}

// ── Adapter para calificaciones con botón guardar ────────────────────────────
class CalificacionAdapter(
    private val alumnosIds: List<String>,
    private val calificaciones: MutableMap<String, Double>,
    private val materiaId: String,
    private val db: FirebaseFirestore,
    private val context: android.content.Context
) : RecyclerView.Adapter<CalificacionAdapter.VH>() {

    class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        val tvAlumno: TextView    = view.findViewById(R.id.tvAlumnoId)
        val etCalif: EditText     = view.findViewById(R.id.etCalificacion)
        val btnGuardar: Button    = view.findViewById(R.id.btnGuardar)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_calificacion, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val alumnoId = alumnosIds[position]
        holder.tvAlumno.text  = "Alumno: $alumnoId"
        holder.etCalif.setText(calificaciones[alumnoId]?.toString() ?: "0.0")

        holder.btnGuardar.setOnClickListener {
            val nueva = holder.etCalif.text.toString().toDoubleOrNull()
            if (nueva == null || nueva < 0 || nueva > 10) {
                Toast.makeText(context, "Ingresa un valor entre 0 y 10", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            db.collection("materias").document(materiaId)
                .collection("alumnos").document(alumnoId)
                .update("calificacion", nueva)
                .addOnSuccessListener {
                    calificaciones[alumnoId] = nueva
                    Toast.makeText(context, "Calificación guardada", Toast.LENGTH_SHORT).show()
                }
                .addOnFailureListener { e ->
                    Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
        }
    }

    override fun getItemCount() = alumnosIds.size
}