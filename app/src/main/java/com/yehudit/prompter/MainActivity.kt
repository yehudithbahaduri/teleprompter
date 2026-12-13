package com.yehudit.prompter

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var repo: ScriptRepository
    private lateinit var prefs: Prefs
    private lateinit var titleInput: EditText
    private lateinit var bodyInput: EditText
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private val adapter = ScriptAdapter()

    /** מזהה התסריט שנמצא כרגע בעורך (null = תסריט חדש שעוד לא נשמר). */
    private var currentId: Long? = null

    /** אם המשתמשת נשלחה לאשר הרשאת חלון צף: האם לפתוח גם מצלמה כשתחזור. */
    private var pendingLaunchWithCamera: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        repo = ScriptRepository(this)
        prefs = Prefs(this)

        // מסך מקצה לקצה (חובה מאנדרואיד 15): מוסיפים ריפוד לפי פסי המערכת והמקלדת
        window.setDecorFitsSystemWindows(false)
        val root = view<View>(R.id.root)
        val base = root.paddingTop
        root.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout()
            )
            v.setPadding(base + i.left, base + i.top, base + i.right, base + i.bottom)
            WindowInsets.CONSUMED
        }

        titleInput = view(R.id.titleInput)
        bodyInput = view(R.id.bodyInput)
        listView = view(R.id.scriptList)
        emptyView = view(R.id.emptyView)
        listView.adapter = adapter
        listView.emptyView = emptyView

        listView.setOnItemClickListener { _, _, position, _ -> load(adapter.getItem(position)) }
        listView.setOnItemLongClickListener { _, _, position, _ ->
            confirmDelete(adapter.getItem(position)); true
        }

        view<View>(R.id.pasteBtn).setOnClickListener { pasteFromClipboard() }
        view<View>(R.id.saveBtn).setOnClickListener { saveCurrent(showToast = true) }
        view<View>(R.id.newBtn).setOnClickListener { clearEditor() }
        view<View>(R.id.playCameraBtn).setOnClickListener { launch(withCamera = true) }
        view<View>(R.id.playOnlyBtn).setOnClickListener { launch(withCamera = false) }
        view<View>(R.id.settingsBtn).setOnClickListener { showSettings() }
        view<View>(R.id.remoteBtn).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        if (savedInstanceState != null) {
            currentId = savedInstanceState.getLong(STATE_ID, -1L).takeIf { it >= 0 }
            pendingLaunchWithCamera = if (savedInstanceState.containsKey(STATE_PENDING))
                savedInstanceState.getBoolean(STATE_PENDING) else null
        } else {
            handleShareIntent(intent)
        }
        refreshList()
        askNotificationPermissionOnce()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        currentId?.let { outState.putLong(STATE_ID, it) }
        pendingLaunchWithCamera?.let { outState.putBoolean(STATE_PENDING, it) }
    }

    override fun onResume() {
        super.onResume()
        val remoteOn = RemoteKeyService.isEnabled(this)
        view<TextView>(R.id.remoteStatus).setText(if (remoteOn) R.string.remote_on else R.string.remote_off)
        view<View>(R.id.remoteBtn).visibility = if (remoteOn) View.GONE else View.VISIBLE
        val pending = pendingLaunchWithCamera
        if (pending != null && Settings.canDrawOverlays(this)) {
            pendingLaunchWithCamera = null
            launch(pending)
        }
    }

    // ---------- תסריטים ----------

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
        setIntent(Intent(this, MainActivity::class.java))
        if (text.isNullOrEmpty()) return
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val script = repo.save(null, subject, text)
        load(script)
        refreshList()
        toast(R.string.shared_saved)
    }

    private fun load(script: Script) {
        currentId = script.id
        titleInput.setText(script.title)
        bodyInput.setText(script.body)
    }

    private fun clearEditor() {
        currentId = null
        titleInput.setText("")
        bodyInput.setText("")
        bodyInput.requestFocus()
    }

    /** שומר את מה שבעורך. מחזיר את התסריט השמור או null אם הטקסט ריק. */
    private fun saveCurrent(showToast: Boolean): Script? {
        val body = bodyInput.text.toString()
        if (body.isBlank()) {
            toast(R.string.empty_body)
            return null
        }
        val script = repo.save(currentId, titleInput.text.toString(), body)
        currentId = script.id
        if (titleInput.text.isBlank()) titleInput.setText(script.title)
        refreshList()
        if (showToast) toast(R.string.saved)
        return script
    }

    private fun pasteFromClipboard() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrEmpty()) {
            toast(R.string.clipboard_empty)
            return
        }
        val start = bodyInput.selectionStart.coerceAtLeast(0)
        val end = bodyInput.selectionEnd.coerceAtLeast(0)
        bodyInput.text.replace(minOf(start, end), maxOf(start, end), text)
    }

    private fun confirmDelete(script: Script) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(script.title)
            .setPositiveButton(R.string.delete) { _, _ ->
                repo.delete(script.id)
                if (currentId == script.id) clearEditor()
                refreshList()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun refreshList() {
        adapter.items = repo.all()
        adapter.notifyDataSetChanged()
    }

    // ---------- הפעלה ----------

    private fun launch(withCamera: Boolean) {
        val script = saveCurrent(showToast = false) ?: return
        if (!Settings.canDrawOverlays(this)) {
            AlertDialog.Builder(this)
                .setTitle(R.string.overlay_perm_title)
                .setMessage(R.string.overlay_perm_msg)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    pendingLaunchWithCamera = withCamera
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    )
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        OverlayService.show(this, script.id)
        if (withCamera) openCamera()
    }

    private fun openCamera() {
        // מצב וידאו של המצלמה המובנית; אם אין – מצב תמונה. לא דורש הרשאת מצלמה.
        val candidates = listOf(
            Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        toast(R.string.no_camera)
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (prefs.askedNotificationPermission) return
        prefs.askedNotificationPermission = true
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    // ---------- הגדרות ----------

    private fun showSettings() {
        val v = layoutInflater.inflate(R.layout.dialog_settings, null)
        bindSeek(v, R.id.fontSeek, R.id.fontLabel, R.string.font_size, Prefs.FONT_MIN, Prefs.FONT_MAX, prefs.fontSizeSp) {
            prefs.fontSizeSp = it
        }
        bindSeek(v, R.id.speedSeek, R.id.speedLabel, R.string.speed, Prefs.SPEED_MIN, Prefs.SPEED_MAX, prefs.speedLevel) {
            prefs.speedLevel = it
        }
        bindSeek(v, R.id.opacitySeek, R.id.opacityLabel, R.string.opacity, 0, 100, prefs.bgOpacityPercent, suffix = "%") {
            prefs.bgOpacityPercent = it
        }
        v.findViewById<android.widget.Switch>(R.id.remoteResetSwitch)!!.apply {
            isChecked = prefs.remoteResetOnStop
            setOnCheckedChangeListener { _, checked -> prefs.remoteResetOnStop = checked }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.settings)
            .setView(v)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun bindSeek(
        root: View, seekId: Int, labelId: Int, labelRes: Int,
        min: Int, max: Int, value: Int, suffix: String = "", onChange: (Int) -> Unit,
    ) {
        val seek = root.findViewById<SeekBar>(seekId)!!
        val label = root.findViewById<TextView>(labelId)!!
        fun render(x: Int) { label.text = "${getString(labelRes)}: $x$suffix" }
        seek.min = min
        seek.max = max
        seek.progress = value
        render(value)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) {
                render(progress)
                if (fromUser) onChange(progress)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }

    private fun <T : View> view(id: Int): T = findViewById<T>(id)!!

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private inner class ScriptAdapter : BaseAdapter() {
        var items: List<Script> = emptyList()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_script, parent, false)
            val s = items[position]
            view.findViewById<TextView>(R.id.itemTitle)!!.text = s.title.ifBlank { getString(R.string.untitled) }
            view.findViewById<TextView>(R.id.itemPreview)!!.text = s.body.replace('\n', ' ').take(120)
            return view
        }
    }

    companion object {
        private const val STATE_ID = "current_id"
        private const val STATE_PENDING = "pending_launch"
    }
}
