package com.devicehealth.monitor

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

data class VaultApp(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

class PrivateSpaceActivity : AppCompatActivity() {

    private lateinit var rvVaultApps: RecyclerView
    private lateinit var tvVaultCount: TextView
    private lateinit var tvEmptyVault: TextView
    private val vaultApps = mutableListOf<VaultApp>()
    private lateinit var adapter: VaultAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_private_space)

        rvVaultApps = findViewById(R.id.rvVaultApps)
        tvVaultCount = findViewById(R.id.tvVaultCount)
        tvEmptyVault = findViewById(R.id.tvEmptyVault)

        adapter = VaultAdapter(vaultApps) { app ->
            val launch = packageManager.getLaunchIntentForPackage(app.packageName)
            if (launch != null) {
                startActivity(launch)
            } else {
                Toast.makeText(this, "Cannot launch ${app.label}", Toast.LENGTH_SHORT).show()
            }
        }
        rvVaultApps.layoutManager = GridLayoutManager(this, 3)
        rvVaultApps.adapter = adapter

        findViewById<TextView>(R.id.btnManageApps).setOnClickListener { openAppPicker() }
        findViewById<TextView>(R.id.btnLock).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnChangePin).setOnClickListener { showChangePinDialog() }

        loadSavedApps()
    }

    override fun onPause() {
        super.onPause()
        // Auto-lock when leaving screen
        if (!isChangingConfigurations) {
            finish()
        }
    }

    private fun getSavedSet(): MutableSet<String> {
        val prefs = getSharedPreferences("dh_vault", Context.MODE_PRIVATE)
        return HashSet(prefs.getStringSet("apps", emptySet()) ?: emptySet())
    }

    private fun saveSet(set: Set<String>) {
        getSharedPreferences("dh_vault", Context.MODE_PRIVATE)
            .edit()
            .putStringSet("apps", set)
            .apply()
    }

    private fun loadSavedApps() {
        vaultApps.clear()
        val saved = getSavedSet()
        val pm = packageManager
        for (pkg in saved) {
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(ai).toString()
                val icon = pm.getApplicationIcon(ai)
                vaultApps.add(VaultApp(pkg, label, icon))
            } catch (_: Exception) {
                // App uninstalled
            }
        }
        vaultApps.sortBy { it.label.lowercase() }
        adapter.notifyDataSetChanged()
        tvVaultCount.text = "${vaultApps.size} app(s) in drawer"
        tvEmptyVault.visibility = if (vaultApps.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openAppPicker() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { it.first != packageName }
            .sortedBy { it.second.lowercase() }

        val saved = getSavedSet()
        val labels = resolved.map { it.second }.toTypedArray()
        val checked = BooleanArray(resolved.size) { saved.contains(resolved[it].first) }

        AlertDialog.Builder(this)
            .setTitle("Select apps for Private space")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                val pkg = resolved[which].first
                if (isChecked) saved.add(pkg) else saved.remove(pkg)
            }
            .setPositiveButton("Save") { _, _ ->
                saveSet(saved)
                loadSavedApps()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showChangePinDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "New 4+ digit PIN"
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Change PIN")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newPin = input.text.toString().trim()
                if (newPin.length >= 4) {
                    getSharedPreferences("dh_vault", Context.MODE_PRIVATE)
                        .edit()
                        .putString("pin", newPin)
                        .apply()
                    Toast.makeText(this, "PIN updated", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Enter at least 4 digits", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private class VaultAdapter(
        private val items: List<VaultApp>,
        private val onClick: (VaultApp) -> Unit
    ) : RecyclerView.Adapter<VaultAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.ivAppIcon)
            val name: TextView = v.findViewById(R.id.tvAppName)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_vault_app, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.icon.setImageDrawable(item.icon)
            holder.name.text = item.label
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
