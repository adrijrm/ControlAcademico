package com.adrijrn.controlacademico

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore
    private lateinit var prefs: SharedPreferences

    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnLogin: Button
    private lateinit var btnRegister: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvToggle: TextView

    private var isLoginMode = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()
        prefs = getSharedPreferences("session", MODE_PRIVATE)

        // Si ya hay sesión guardada, ir directo al home
        val savedUid = prefs.getString("uid", null)
        val savedRol = prefs.getString("rol", null)
        if (savedUid != null && savedRol != null) {
            navigateByRole(savedRol)
            return
        }

        initViews()
        setupListeners()
    }

    private fun initViews() {
        etEmail     = findViewById(R.id.etEmail)
        etPassword  = findViewById(R.id.etPassword)
        btnLogin    = findViewById(R.id.btnLogin)
        btnRegister = findViewById(R.id.btnRegister)
        progressBar = findViewById(R.id.progressBar)
        tvToggle    = findViewById(R.id.tvToggle)
    }

    private fun setupListeners() {
        btnLogin.setOnClickListener {
            val email    = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()
            if (validateInputs(email, password)) loginUser(email, password)
        }

        btnRegister.setOnClickListener {
            val email    = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()
            if (validateInputs(email, password)) registerUser(email, password)
        }

        tvToggle.setOnClickListener {
            isLoginMode = !isLoginMode
            btnLogin.visibility    = if (isLoginMode) View.VISIBLE else View.GONE
            btnRegister.visibility = if (isLoginMode) View.GONE else View.VISIBLE
            tvToggle.text = if (isLoginMode) "¿No tienes cuenta? Regístrate" else "¿Ya tienes cuenta? Inicia sesión"
        }
    }

    private fun validateInputs(email: String, password: String): Boolean {
        if (email.isEmpty()) {
            etEmail.error = "Ingresa tu correo"
            return false
        }
        if (password.length < 6) {
            etPassword.error = "Mínimo 6 caracteres"
            return false
        }
        return true
    }

    private fun loginUser(email: String, password: String) {
        showLoading(true)
        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                val uid = result.user!!.uid
                fetchUserRole(uid)
            }
            .addOnFailureListener { e ->
                showLoading(false)
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun registerUser(email: String, password: String) {
        showLoading(true)
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                val uid = result.user!!.uid
                // Nuevo usuario: rol "alumno" por defecto
                val userData = mapOf(
                    "email"  to email,
                    "nombre" to email.substringBefore("@"),
                    "rol"    to "alumno"
                )
                db.collection("users").document(uid)
                    .set(userData)
                    .addOnSuccessListener {
                        saveSession(uid, "alumno")
                        navigateByRole("alumno")
                    }
                    .addOnFailureListener { e ->
                        showLoading(false)
                        Toast.makeText(this, "Error al guardar datos: ${e.message}", Toast.LENGTH_LONG).show()
                    }
            }
            .addOnFailureListener { e ->
                showLoading(false)
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun fetchUserRole(uid: String) {
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                showLoading(false)
                if (doc.exists()) {
                    val rol = doc.getString("rol") ?: "alumno"
                    saveSession(uid, rol)
                    navigateByRole(rol)
                } else {
                    Toast.makeText(this, "Usuario no encontrado en base de datos", Toast.LENGTH_LONG).show()
                }
            }
            .addOnFailureListener { e ->
                showLoading(false)
                Toast.makeText(this, "Error al obtener rol: ${e.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun saveSession(uid: String, rol: String) {
        prefs.edit()
            .putString("uid", uid)
            .putString("rol", rol)
            .apply()
    }

    private fun navigateByRole(rol: String) {
        val intent = when (rol) {
            "admin"    -> Intent(this, AdminActivity::class.java)
            "profesor" -> Intent(this, ProfesorActivity::class.java)
            else       -> Intent(this, AlumnoActivity::class.java)
        }
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
    }

    private fun showLoading(show: Boolean) {
        progressBar.visibility = if (show) View.VISIBLE else View.GONE
        btnLogin.isEnabled    = !show
        btnRegister.isEnabled = !show
    }
}