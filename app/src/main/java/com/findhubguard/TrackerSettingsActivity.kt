package com.findhubguard

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.io.File

class TrackerSettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var name: String
    private var soundEnter = ""
    private var soundExit = ""
    private var currentIcon = "builtin:ic_tracker_default"
    private lateinit var btnEnter: Button
    private lateinit var btnExit: Button
    private lateinit var iconPreview: ImageView

    private val REQ_ENTER = 11
    private val REQ_EXIT = 12

    private val cropLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            try {
                // Crop output was written to temp file, NOT returned in data.data
                val tmpFile = File(cacheDir, "crop_temp.png")
                if (tmpFile.exists()) {
                    val bmp = BitmapFactory.decodeFile(tmpFile.absolutePath)
                    if (bmp != null) {
                        val cropped = cropToSquare(bmp)
                        val ref = TrackerIconHelper.saveCustomIcon(this, name, cropped)
                        currentIcon = ref
                        updateIconPreview()
                        tmpFile.delete()
                        return@registerForActivityResult
                    }
                }
                // Fallback: try reading from result data URI
                val uri = result.data?.data ?: return@registerForActivityResult
                val inputStream = contentResolver.openInputStream(uri) ?: return@registerForActivityResult
                val bmp = BitmapFactory.decodeStream(inputStream)
                inputStream.close()
                val cropped = cropToSquare(bmp)
                val ref = TrackerIconHelper.saveCustomIcon(this, name, cropped)
                currentIcon = ref
                updateIconPreview()
            } catch (_: Exception) {}
        }
    }

    private val galleryLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            launchCrop(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)
        name = intent.getStringExtra("name") ?: ""
        val meta = prefs.getMeta(name)
        soundEnter = meta.optString("soundEnter")
        soundExit = meta.optString("soundExit")
        currentIcon = meta.optString("icon", "builtin:ic_tracker_default")
        val leashSw = findViewById<android.widget.Switch>(R.id.leashEnabled)
        val leashMax = findViewById<EditText>(R.id.leashMax)
        leashSw.isChecked = meta.optBoolean("leashEnabled", false)
        leashMax.setText(meta.optInt("leashMax", 100).toString())
        val alertEvery = findViewById<EditText>(R.id.alertEvery)
        alertEvery.setText(meta.optInt("alertEvery", 30).toString())

        findViewById<TextView>(R.id.title).text = name

        iconPreview = findViewById(R.id.iconPreview)
        updateIconPreview()
        findViewById<Button>(R.id.changeIcon).setOnClickListener { showIconPickerDialog() }

        val typeGroup = findViewById<RadioGroup>(R.id.type)
        typeGroup.check(if (meta.optString("type") == "pet") R.id.typePet else R.id.typeObject)

        val species = findViewById<EditText>(R.id.species)
        species.setText(meta.optString("species"))

        val swEnter = findViewById<android.widget.Switch>(R.id.notifyEnter)
        val swExit = findViewById<android.widget.Switch>(R.id.notifyExit)
        swEnter.isChecked = meta.optBoolean("notifyEnter", true)
        swExit.isChecked = meta.optBoolean("notifyExit", true)

        btnEnter = findViewById(R.id.soundEnter)
        btnExit = findViewById(R.id.soundExit)
        updateSoundLabels()
        btnEnter.setOnClickListener { pickSound(REQ_ENTER, soundEnter) }
        btnExit.setOnClickListener { pickSound(REQ_EXIT, soundExit) }

        findViewById<Button>(R.id.save).setOnClickListener {
            val m = JSONObject()
            m.put("type", if (typeGroup.checkedRadioButtonId == R.id.typePet) "pet" else "object")
            m.put("species", species.text.toString().trim())
            m.put("notifyEnter", swEnter.isChecked)
            m.put("notifyExit", swExit.isChecked)
            m.put("soundEnter", soundEnter)
            m.put("soundExit", soundExit)
            m.put("leashEnabled", leashSw.isChecked)
            m.put("leashMax", leashMax.text.toString().toIntOrNull() ?: 100)
            m.put("alertEvery", alertEvery.text.toString().toIntOrNull() ?: 30)
            m.put("icon", currentIcon)
            prefs.setMeta(name, m)
            Notifications.applyChannel(this, name, "enter", m)
            Notifications.applyChannel(this, name, "exit", m)
            Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun updateIconPreview() {
        iconPreview.setImageDrawable(TrackerIconHelper.loadIcon(this, currentIcon))
    }

    private fun showIconPickerDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_icon_picker, null)
        val grid = dialogView.findViewById<RecyclerView>(R.id.iconGrid)
        grid.layoutManager = GridLayoutManager(this, 3)

        val allOptions = TrackerIconHelper.builtInIcons.toMutableList()
        // Add "Custom photo" as the last option
        val customOption = TrackerIconHelper.IconOption(R.drawable.ic_tracker_default, "custom:pick", R.string.icon_custom)

        val adapter = IconPickerAdapter(allOptions + customOption, currentIcon) { selected ->
            if (selected.key == "custom:pick") {
                openGallery()
            } else {
                currentIcon = selected.key
                updateIconPreview()
            }
        }
        grid.adapter = adapter

        AlertDialog.Builder(this)
            .setTitle(R.string.icon_picker_title)
            .setView(dialogView)
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openGallery() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        galleryLauncher.launch(intent)
    }

    private fun launchCrop(imageUri: Uri) {
        try {
            val cropIntent = Intent("com.android.camera.action.CROP").apply {
                setDataAndType(imageUri, "image/*")
                putExtra("crop", "true")
                putExtra("aspectX", 1)
                putExtra("aspectY", 1)
                putExtra("outputX", 256)
                putExtra("outputY", 256)
                putExtra("return-data", false)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Use a temp file for crop output
            val tmpFile = File(cacheDir, "crop_temp.png")
            val tmpUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", tmpFile)
            cropIntent.putExtra(MediaStore.EXTRA_OUTPUT, tmpUri)
            cropLauncher.launch(cropIntent)
        } catch (_: Exception) {
            // If crop activity not available, just use the original
            try {
                val inputStream = contentResolver.openInputStream(imageUri) ?: return
                val bmp = BitmapFactory.decodeStream(inputStream)
                inputStream.close()
                val cropped = cropToSquare(bmp)
                currentIcon = TrackerIconHelper.saveCustomIcon(this, name, cropped)
                updateIconPreview()
            } catch (_: Exception) {}
        }
    }

    private fun cropToSquare(bitmap: Bitmap): Bitmap {
        val size = minOf(bitmap.width, bitmap.height)
        if (size <= 0) return bitmap
        val x = (bitmap.width - size) / 2
        val y = (bitmap.height - size) / 2
        val cropped = Bitmap.createBitmap(bitmap, x, y, size, size)
        return Bitmap.createScaledBitmap(cropped, 256, 256, true)
    }

    private fun pickSound(req: Int, current: String) {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,
            RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        if (current.isNotEmpty())
            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
        startActivityForResult(i, req)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data == null) return
        val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        val s = uri?.toString() ?: ""
        if (requestCode == REQ_ENTER) soundEnter = s else if (requestCode == REQ_EXIT) soundExit = s
        updateSoundLabels()
    }

    private fun ringtoneName(uri: String): String {
        if (uri.isEmpty()) return getString(R.string.sound_default)
        return try {
            RingtoneManager.getRingtone(this, Uri.parse(uri))?.getTitle(this) ?: uri
        } catch (e: Exception) { uri }
    }

    private fun updateSoundLabels() {
        btnEnter.text = getString(R.string.sound_enter_fmt, ringtoneName(soundEnter))
        btnExit.text = getString(R.string.sound_exit_fmt, ringtoneName(soundExit))
    }

    /** Simple adapter for the icon grid picker. */
    private class IconPickerAdapter(
        private val items: List<TrackerIconHelper.IconOption>,
        private val selected: String,
        private val onClick: (TrackerIconHelper.IconOption) -> Unit
    ) : RecyclerView.Adapter<IconPickerAdapter.VH>() {

        class VH(val view: ImageView) : RecyclerView.ViewHolder(view)

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
            val iv = ImageView(parent.context).apply {
                val density = parent.context.resources.displayMetrics.density
                val cellPx = (72 * density).toInt()
                layoutParams = android.view.ViewGroup.LayoutParams(cellPx, cellPx)
                val dp8 = (8 * density).toInt()
                setPadding(dp8, dp8, dp8, dp8)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val bg = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0x00000000)
                    setStroke(2, 0x00000000)
                }
                background = bg
                isClickable = true
                isFocusable = true
            }
            return VH(iv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val ctx = holder.view.context
            holder.view.setImageDrawable(TrackerIconHelper.loadIcon(ctx, item.key))

            // Highlight selected
            val isSelected = item.key == selected
            val bg = holder.view.background as? android.graphics.drawable.GradientDrawable
            bg?.setStroke(
                if (isSelected) (3 * ctx.resources.displayMetrics.density).toInt() else 0,
                if (isSelected) 0xFF006A67.toInt() else 0x00000000
            )
            if (item.key == "custom:pick") {
                // Show a camera/gallery icon overlay for the custom option
                holder.view.alpha = 0.7f
            } else {
                holder.view.alpha = 1.0f
            }

            holder.view.setOnClickListener { onClick(item) }
        }

        override fun getItemCount() = items.size
    }
}
