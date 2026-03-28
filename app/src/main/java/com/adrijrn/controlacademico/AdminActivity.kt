package com.adrijrn.controlacademico

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FirebaseFirestore

class AdminActivity: AppCompatActivity() {

    private lateinit var db: FirebaseFirestore
    private lateinit var prefs: SharedPreferences

    private lateinit var tvNombre: TextView
    private lateinit var btnGestionUsuarios: Button
    private lateinit var btnGestionMaterias: Button
    private lateinit var btnCrearMateria: Button
    private lateinit var rvLista: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var btnCerrarSesion: Button

    private var seccion = "" // "usuarios" | "materias"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_admin)

        db    = FirebaseFirestore.getInstance()
        prefs = getSharedPreferences("session", MODE_PRIVATE)

        initViews()
        setupListeners()
    }

    private fun initViews() {
        tvNombre           = findViewById(R.id.tvNombre)
        btnGestionUsuarios = findViewById(R.id.btnGestionUsuarios)
        btnGestionMaterias = findViewById(R.id.btnGestionMaterias)
        btnCrearMateria    = findViewById(R.id.btnCrearMateria)
        rvLista            = findViewById(R.id.rvLista)
        progressBar        = findViewById(R.id.progressBar)
        tvEmpty            = findViewById(R.id.tvEmpty)
        btnCerrarSesion    = findViewById(R.id.btnCerrarSesion)

        rvLista.layoutManager = LinearLayoutManager(this)

        val uid = prefs.getString("uid", "") ?: ""
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                tvNombre.text = "Admin: ${doc.getString("nombre") ?: "Admin"}"
            }
    }

    private fun setupListeners() {
        btnGestionUsuarios.setOnClickListener {
            seccion = "usuarios"
            btnCrearMateria.visibility = View.GONE
            cargarUsuarios()
        }

        btnGestionMaterias.setOnClickListener {
            seccion = "materias"
            btnCrearMateria.visibility = View.VISIBLE
            cargarMaterias()
        }

        btnCrearMateria.setOnClickListener { dialogCrearMateria() }

        btnCerrarSesion.setOnClickListener {
            prefs.edit().clear().apply()
            startActivity(Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
        }
    }

    // ── USUARIOS ─────────────────────────────────────────────────────────────
    private fun cargarUsuarios() {
        showLoading(true)
        rvLista.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE

        db.collection("users").get()
            .addOnSuccessListener { result ->
                showLoading(false)
                if (result.isEmpty) { mostrarVacio("No hay usuarios registrados"); return@addOnSuccessListener }

                val usuarios = result.documents.map { doc ->
                    Triple(doc.id, doc.getString("nombre") ?: "Sin nombre", doc.getString("rol") ?: "alumno")
                }
                rvLista.adapter = UsuarioAdapter(usuarios) { userId, nombreActual, rolActual ->
                    dialogCambiarRol(userId, nombreActual, rolActual)
                }
            }
            .addOnFailureListener { showLoading(false) }
    }

    private fun dialogCambiarRol(userId: String, nombre: String, rolActual: String) {
        val roles = arrayOf("alumno", "profesor", "admin")
        val indexActual = roles.indexOf(rolActual).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Cambiar rol de $nombre")
            .setSingleChoiceItems(roles, indexActual, null)
            .setPositiveButton("Guardar") { dialog, _ ->
                val lv = (dialog as AlertDialog).listView
                val nuevoRol = roles[lv.checkedItemPosition]
                db.collection("users").document(userId)
                    .update("rol", nuevoRol)
                    .addOnSuccessListener {
                        Toast.makeText(this, "Rol actualizado a $nuevoRol", Toast.LENGTH_SHORT).show()
                        cargarUsuarios()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ── MATERIAS ──────────────────────────────────────────────────────────────
    private fun cargarMaterias() {
        showLoading(true)
        rvLista.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE

        db.collection("materias").get()
            .addOnSuccessListener { result ->
                showLoading(false)
                if (result.isEmpty) { mostrarVacio("No hay materias creadas"); return@addOnSuccessListener }

                val materias = result.documents.map { doc ->
                    Triple(
                        doc.id,
                        doc.getString("nombre")  ?: "Sin nombre",
                        doc.getString("horario") ?: "Sin horario"
                    )
                }
                rvLista.adapter = MateriaAdapter(materias) { materiaId, nombre ->
                    dialogAsignarProfesor(materiaId, nombre)
                }
            }
            .addOnFailureListener { showLoading(false) }
    }

    private fun dialogCrearMateria() {
        val view = layoutInflater.inflate(R.layout.dialog_crear_materia, null)
        AlertDialog.Builder(this)
            .setTitle("Nueva materia")
            .setView(view)
            .setPositiveButton("Crear") { _, _ ->
                val nombre  = view.findViewById<EditText>(R.id.etNombreMateria).text.toString().trim()
                val horario = view.findViewById<EditText>(R.id.etHorario).text.toString().trim()
                if (nombre.isEmpty()) { Toast.makeText(this, "Ingresa el nombre", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val data = mapOf("nombre" to nombre, "horario" to horario, "profesorId" to "")
                db.collection("materias").add(data)
                    .addOnSuccessListener {
                        Toast.makeText(this, "Materia creada", Toast.LENGTH_SHORT).show()
                        cargarMaterias()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun dialogAsignarProfesor(materiaId: String, nombreMateria: String) {
        showLoading(true)
        db.collection("users").whereEqualTo("rol", "profesor").get()
            .addOnSuccessListener { result ->
                showLoading(false)
                if (result.isEmpty) {
                    Toast.makeText(this, "No hay profesores registrados", Toast.LENGTH_SHORT).show()
                    return@addOnSuccessListener
                }
                val profesores = result.documents.map { it.id to (it.getString("nombre") ?: it.id) }
                val nombres = profesores.map { it.second }.toTypedArray()

                AlertDialog.Builder(this)
                    .setTitle("Asignar profesor a $nombreMateria")
                    .setItems(nombres) { _, index ->
                        val (profId, profNombre) = profesores[index]
                        db.collection("materias").document(materiaId)
                            .update("profesorId", profId)
                            .addOnSuccessListener {
                                Toast.makeText(this, "$profNombre asignado", Toast.LENGTH_SHORT).show()
                                cargarMaterias()
                            }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .addOnFailureListener { showLoading(false) }
    }

    // ── HELPERS ───────────────────────────────────────────────────────────────
    private fun mostrarVacio(msg: String) {
        rvLista.visibility = View.GONE
        tvEmpty.text       = msg
        tvEmpty.visibility = View.VISIBLE
    }

    private fun showLoading(show: Boolean) {
        progressBar.visibility = if (show) View.VISIBLE else View.GONE
    }
}

// ── Adapter Usuarios ─────────────────────────────────────────────────────────
class UsuarioAdapter(
    private val items: List<Triple<String, String, String>>,
    private val onCambiarRol: (String, String, String) -> Unit
) : RecyclerView.Adapter<UsuarioAdapter.VH>() {

    class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        val tvNombre: TextView = view.findViewById(R.id.tvNombreUsuario)
        val tvRol: TextView    = view.findViewById(R.id.tvRol)
        val btnCambiar: Button = view.findViewById(R.id.btnCambiarRol)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_usuario, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val (id, nombre, rol) = items[position]
        holder.tvNombre.text = nombre
        holder.tvRol.text    = "Rol: $rol"
        holder.btnCambiar.setOnClickListener { onCambiarRol(id, nombre, rol) }
    }

    override fun getItemCount() = items.size
}

// ── Adapter Materias ──────────────────────────────────────────────────────────
class MateriaAdapter(
    private val items: List<Triple<String, String, String>>,
    private val onAsignar: (String, String) -> Unit
) : RecyclerView.Adapter<MateriaAdapter.VH>() {

    class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        val tvNombre: TextView  = view.findViewById(R.id.tvNombreMateria)
        val tvHorario: TextView = view.findViewById(R.id.tvHorarioMateria)
        val btnAsignar: Button  = view.findViewById(R.id.btnAsignarProfesor)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_materia, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val (id, nombre, horario) = items[position]
        holder.tvNombre.text  = nombre
        holder.tvHorario.text = horario
        holder.btnAsignar.setOnClickListener { onAsignar(id, nombre) }
    }

    override fun getItemCount() = items.size
}
