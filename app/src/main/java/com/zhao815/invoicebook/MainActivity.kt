package com.zhao815.invoicebook

import android.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Dialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.WindowInsetsControllerCompat
import com.zhao815.invoicebook.data.Backup
import com.zhao815.invoicebook.data.Entry
import com.zhao815.invoicebook.data.Store
import com.zhao815.invoicebook.ui.Font
import com.zhao815.invoicebook.ui.Palette
import com.zhao815.invoicebook.ui.Space
import com.zhao815.invoicebook.ui.addRow
import com.zhao815.invoicebook.ui.badge
import com.zhao815.invoicebook.ui.cardGroup
import com.zhao815.invoicebook.ui.chip
import com.zhao815.invoicebook.ui.chipRow
import com.zhao815.invoicebook.ui.dp
import com.zhao815.invoicebook.ui.emptyState
import com.zhao815.invoicebook.ui.fileKind
import com.zhao815.invoicebook.ui.filledButton
import com.zhao815.invoicebook.ui.formRow
import com.zhao815.invoicebook.ui.hideKeyboard
import com.zhao815.invoicebook.ui.infoRow
import com.zhao815.invoicebook.ui.largeHeader
import com.zhao815.invoicebook.ui.money
import com.zhao815.invoicebook.ui.navBar
import com.zhao815.invoicebook.ui.outlinedButton
import com.zhao815.invoicebook.ui.rounded
import com.zhao815.invoicebook.ui.routeRow
import com.zhao815.invoicebook.ui.sectionHeader
import com.zhao815.invoicebook.ui.segmented
import com.zhao815.invoicebook.ui.showKeyboard
import com.zhao815.invoicebook.ui.tapRipple
import com.zhao815.invoicebook.ui.textButton
import com.zhao815.invoicebook.ui.toast
import com.zhao815.invoicebook.ui.tv
import com.zhao815.invoicebook.ui.valueRow
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.time.YearMonth
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var scroll: ScrollView
    private lateinit var listBox: LinearLayout

    private var view = "list"
    private var query = ""
    private var tagFilter = ""
    private var statusFilter = 0          // 0 全部 / 1 本月 / 2 未报销
    private var currentId = ""
    private var draft: Entry? = null
    private var editSnapshot = ""
    private var removedFiles = mutableListOf<String>()
    private var uiBuilt = false

    // 编辑页控件
    private var fHead: EditText? = null
    private var fParty: EditText? = null
    private var fPurpose: EditText? = null
    private var selectionMode = false
    // 逐张分享队列：微信对系统多文件分享只收图片（官方限制），
    // 所以多选后按顺序一张一张调起微信的单文件分享
    private var shareQueue = mutableListOf<java.io.File>()
    private var shareIndex = 0
    private var shareStamp = 0L
    private var selectedIds = mutableSetOf<String>()

    private var fRouteStart: EditText? = null
    private var fRouteEnd: EditText? = null
    private var fAmount: EditText? = null
    private var fTags: EditText? = null
    private var fNote: EditText? = null

    // ---------- 系统选择器 ----------
    private var pickFilesCallback: ((List<Uri>) -> Unit)? = null
    private val pickFiles = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val cb = pickFilesCallback
        pickFilesCallback = null
        if (cb != null && uris.isNotEmpty()) cb(uris)
    }

    private var saveCallback: ((Uri) -> Unit)? = null
    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val cb = saveCallback
        saveCallback = null
        if (uri != null) cb?.invoke(uri)
    }

    private var importCallback: ((Uri) -> Unit)? = null
    private val openDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = importCallback
        importCallback = null
        if (uri != null) cb?.invoke(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Palette.refresh(this)
        applyWindowColor()
        Store.init(this)
        if (savedInstanceState != null) restoreState(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        if (!Store.hasPermission(this)) {
            setContentView(permissionView())
            return
        }
        uiBuilt = true
        render()
        maybeShowGuide()
    }

    /** 这些说明只在第一次打开时说一遍，不往每个页面上贴小字。 */
    private fun maybeShowGuide() {
        val sp = getSharedPreferences("invoicebook", MODE_PRIVATE)
        if (sp.getBoolean("guide_shown", false)) return
        MaterialAlertDialogBuilder(this)
            .setTitle("发票本")
            .setMessage(
                "发票文件存在 文档/发票本，文件管理器里能直接拷走。\n\n" +
                    "不联网、不上传、不用账号。\n\n" +
                    "导入后填抬头、对方、金额，列表自动合计。\n\n" +
                    "手机丢了就靠备份：设置 → 导出备份，偶尔导一次。"
            )
            .setPositiveButton("开始用") { _, _ ->
                sp.edit().putBoolean("guide_shown", true).apply()
            }
            .setCancelable(false)
            .show()
    }

    override fun onResume() {
        super.onResume()
        // 从微信发完一张回到本应用：30 秒内回来就接着弹下一张，
        // 超过 30 秒说明你不打算继续了，自动停掉队列
        if (shareQueue.isNotEmpty() && shareIndex < shareQueue.size) {
            if (SystemClock.elapsedRealtime() - shareStamp > 30_000) {
                shareQueue.clear()
                toast("逐张分享已停止")
            } else {
                shareNext()
            }
            return
        }
        if (uiBuilt && view == "list") render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("view", view)
        outState.putString("currentId", currentId)
        outState.putString("query", query)
        outState.putString("tagFilter", tagFilter)
        outState.putInt("statusFilter", statusFilter)
        outState.putString("snapshot", editSnapshot)
        draft?.let {
            readEditInto(it)
            outState.putString("draft", it.toJson().toString())
        }
    }

    private fun restoreState(b: Bundle) {
        view = b.getString("view") ?: "list"
        currentId = b.getString("currentId") ?: ""
        query = b.getString("query") ?: ""
        tagFilter = b.getString("tagFilter") ?: ""
        statusFilter = b.getInt("statusFilter", 0)
        editSnapshot = b.getString("snapshot") ?: ""
        b.getString("draft")?.let { json ->
            draft = try { Entry.fromJson(JSONObject(json)) } catch (e: Exception) { null }
        }
    }

    private fun applyWindowColor() {
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        WindowInsetsControllerCompat(window, window.decorView).let {
            it.isAppearanceLightStatusBars = !Palette.isDark
            it.isAppearanceLightNavigationBars = !Palette.isDark
        }
    }

    private fun handleBack() {
        // 键盘还开着的时候，返回键先收键盘，不要直接退页——iOS 也是这个行为
        val focused = currentFocus
        if (focused is EditText && focused.isFocused) {
            hideKeyboard(focused)
            focused.clearFocus()
            return
        }
        when (view) {
            "list" -> {
                if (query.isNotEmpty() || tagFilter.isNotEmpty() || statusFilter != 0) {
                    query = ""
                    tagFilter = ""
                    statusFilter = 0
                    render()
                } else {
                    finish()
                }
            }
            "edit" -> requestExitEdit()
            else -> {
                view = "list"
                render()
            }
        }
    }

    // ------------------------------------------------------------------
    // 骨架
    // ------------------------------------------------------------------

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        // 固定头部：编辑页/设置页的导航条钉在顶部，不随内容滚动
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        root.addView(header)
        scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Palette.BG)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(scroll)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(28))
        }
        when (view) {
            "list" -> buildList(content)
            "edit" -> buildEdit(header, content)
            "data" -> buildDataFiles(header, content)
            else -> buildSettings(header, content)
        }
        scroll.addView(content)
        if (view == "list") {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Palette.BG)
            }
            root.addView(bar)
            if (selectionMode) buildSelectionActions(bar) else buildListActions(bar)
        }
        setContentView(root)
    }

    // ------------------------------------------------------------------
    // 列表页
    // ------------------------------------------------------------------

    private fun buildList(c: LinearLayout) {
        if (selectionMode) {
            val allPicked = filteredEntries().isNotEmpty() && filteredEntries().all { it.id in selectedIds }
            c.addView(navBar(
                "已选 ${selectedIds.size}",
                leftText = "取消", onLeft = { exitSelection(); render() },
                rightText = if (allPicked) "全不选" else "全选", onRight = { toggleSelectAll(); render() }
            ))
        } else {
            c.addView(largeHeader("发票本", "设置") { view = "settings"; render() })
        }
        c.addView(buildStats(Store.listEntries()))
        c.addView(buildSearch())

        val statusChips = chipRow(listOf("全部", "本月", "未报销", "已报销"), statusFilter) { index ->
            statusFilter = index
            render()
        }
        (statusChips.layoutParams as LinearLayout.LayoutParams).topMargin = dp(12)
        c.addView(statusChips)

        val tags = Store.allTags()
        if (tags.isNotEmpty()) {
            val labels = listOf("全部标签") + tags
            val selected = if (tagFilter.isEmpty()) 0 else tags.indexOf(tagFilter) + 1
            val tagChips = chipRow(labels, selected) { index ->
                tagFilter = if (index == 0) "" else tags[index - 1]
                render()
            }
            (tagChips.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
            c.addView(tagChips)
        }

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        c.addView(listBox)
        fillList()
    }

    /** 列表页底部常驻操作条：发票再多也不用滚到最后去找「导入」。 */
    private fun buildListActions(bar: LinearLayout) {
        bar.setPadding(dp(Space.SCREEN), dp(10), dp(Space.SCREEN), dp(12))
        bar.setBackgroundColor(Palette.BG)
        val line = View(this).apply {
            setBackgroundColor(Palette.SEPARATOR)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }
        bar.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            bottomMargin = dp(10)
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(outlinedButton("手动新建") {
            draft = Entry()
            currentId = ""
            editSnapshot = ""
            removedFiles.clear()
            view = "edit"
            render()
        }, LinearLayout.LayoutParams(0, dp(48), 0.42f))
        row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) })
        row.addView(filledButton("＋ 导入发票文件") { startImport() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(row)
    }

    /** 当前列表（应用了搜索/筛选）——全选和多选分享都基于它。 */
    private fun filteredEntries(): List<Entry> {
        val monthKey = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
        val q = query.trim().lowercase(Locale.getDefault())
        return Store.listEntries().filter { e ->
            val statusOk = when (statusFilter) {
                1 -> e.monthKey() == monthKey
                2 -> !e.reimbursed
                3 -> e.reimbursed
                else -> true
            }
            val tagOk = tagFilter.isEmpty() || e.tags.contains(tagFilter)
            val queryOk = q.isEmpty() || searchFields(e).any { it.lowercase(Locale.getDefault()).contains(q) }
            statusOk && tagOk && queryOk
        }
    }

    private fun exitSelection() {
        selectionMode = false
        selectedIds.clear()
    }

    private fun toggleSel(id: String) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
    }

    private fun toggleSelectAll() {
        val ids = filteredEntries().map { it.id }
        selectedIds = if (ids.isNotEmpty() && ids.all { it in selectedIds }) mutableSetOf()
        else ids.toMutableSet()
    }

    /** 多选底栏：分享 / 批量删除。 */
    private fun buildSelectionActions(bar: LinearLayout) {
        bar.setPadding(dp(Space.SCREEN), dp(10), dp(Space.SCREEN), dp(12))
        bar.setBackgroundColor(Palette.BG)
        bar.addView(View(this).apply {
            setBackgroundColor(Palette.SEPARATOR)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                bottomMargin = dp(10)
            }
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(outlinedButton("删除选中", Palette.DANGER) { deleteSelected() },
            LinearLayout.LayoutParams(0, dp(48), 0.42f))
        row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) })
        row.addView(filledButton("逐张分享 ${selectedIds.size} 条") { shareSelected() },
            LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(row)
    }

    /** 逐张排队分享：勾选的发票文件和行程单按顺序一张一张调起微信，发的是原件。 */
    private fun shareSelected() {
        if (selectedIds.isEmpty()) { toast("先勾选要发的发票"); return }
        val files = Store.listEntries().filter { it.id in selectedIds }
            .flatMap { it.allFiles() }
            .mapNotNull { Store.file(it) }
            .distinctBy { it.absolutePath }
        if (files.isEmpty()) { toast("选中的条目没有文件"); return }
        shareQueue = files.toMutableList()
        shareIndex = 0
        shareNext()
    }

    /** 弹队列里的下一张。微信里发完按返回回到本应用，onResume 会自动接着弹下一张。 */
    private fun shareNext() {
        if (shareIndex >= shareQueue.size) {
            val done = shareQueue.size
            shareQueue.clear()
            toast("已弹完 $done 个文件")
            return
        }
        val file = shareQueue[shareIndex]
        shareIndex++
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val mime = when {
            file.name.endsWith(".pdf", true) -> "application/pdf"
            listOf("jpg","jpeg","png","webp","bmp","heic").any { file.name.endsWith(".$it", true) } -> "image/*"
            else -> "*/*"
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("分享", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        shareStamp = SystemClock.elapsedRealtime()
        try {
            startActivity(send.setPackage("com.tencent.mm"))
        } catch (e: Exception) {
            try {
                startActivity(Intent.createChooser(send.setPackage(null), "第 $shareIndex/${shareQueue.size} 张：${file.name}"))
            } catch (e2: Exception) {
                toast("没有可用的分享应用")
                shareQueue.clear()
            }
        }
    }

    private fun deleteSelected() {
        if (selectedIds.isEmpty()) { toast("先勾选要删的发票"); return }
        val n = selectedIds.size
        MaterialAlertDialogBuilder(this)
            .setTitle("删除选中的 $n 条？")
            .setMessage("发票文件和行程单会一起删掉，删了就找不回来。")
            .setPositiveButton("删除") { _, _ ->
                Store.listEntries().filter { it.id in selectedIds }.forEach { Store.delete(it) }
                exitSelection()
                render()
                toast("已删除 $n 条")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun buildStats(all: List<Entry>): View {
        val total = all.sumOf { it.amountValue() }
        val monthKey = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
        val monthTotal = all.filter { it.monthKey() == monthKey }.sumOf { it.amountValue() }
        val unpaidAmount = all.filter { !it.reimbursed }.sumOf { it.amountValue() }

        val group = cardGroup()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(statCell(money(total.toString()), "全部金额", Palette.ACCENT))
        row.addView(verticalDivider())
        row.addView(statCell(money(monthTotal.toString()), "本月", Palette.TEXT))
        row.addView(verticalDivider())
        row.addView(statCell(money(unpaidAmount.toString()), "未报销", if (unpaidAmount > 0) Palette.DANGER else Palette.TEXT))
        group.addView(row)
        return group
    }

    private fun statCell(value: String, label: String, color: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Space.CARD), dp(16), dp(Space.CARD), dp(16))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            val valueView = tv(value, Font.TITLE3, color, semibold = true, maxLines = 1)
            valueView.setAutoSizeTextTypeUniformWithConfiguration(
                Font.CAP2.toInt(), Font.TITLE3.toInt(), 1, TypedValue.COMPLEX_UNIT_SP
            )
            addView(valueView)
            addView(tv(label, Font.CAP1, Palette.TEXT2, maxLines = 1).apply { setPadding(0, dp(4), 0, 0) })
        }

    private fun verticalDivider(): View = View(this).apply {
        setBackgroundColor(Palette.SEPARATOR)
        layoutParams = LinearLayout.LayoutParams(1, dp(32))
    }

    private fun buildSearch(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Palette.FILL, 28)
            setPadding(dp(16), 0, dp(8), 0)
            minimumHeight = dp(Space.TAP)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(Space.SCREEN)
                rightMargin = dp(Space.SCREEN)
                topMargin = dp(16)
            }
        }
        val edit = EditText(this).apply {
            hint = "搜索抬头、对方、金额、备注"
            setText(query)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.CALLOUT)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TEXT3)
            background = null
            setPadding(0, dp(11), 0, dp(11))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val clear = textButton("×", Palette.TEXT3) {
            query = ""
            edit.setText("")
            render()
        }.apply { visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString() ?: ""
                clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
                fillList()
            }
        })
        box.addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(clear)
        return box
    }

    private fun fillList() {
        listBox.removeAllViews()
        val source = filteredEntries()
        val list = source

        if (list.isEmpty()) {
            listBox.addView(
                if (source.isEmpty()) {
                    emptyState(
                        "▤",
                        "还没有发票",
                        "点下面的「导入发票文件」，选 PDF 发票进来"
                    )
                } else {
                    emptyState("⌕", "没有符合条件的", "换个关键词，或点「全部」清掉筛选")
                }
            )
            return
        }

        val group = cardGroup()
        for (e in list) group.addRow(listRow(e))
        listBox.addView(group)
    }

    private fun searchFields(e: Entry): List<String> = listOf(
        e.head, e.party, e.partyInfo, e.purpose, e.datetime, e.route,
        e.amount, e.note, e.sourceTitle, e.tags.joinToString(" ")
    ) + e.files + e.extras

    private fun listRow(e: Entry): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Space.CARD), dp(12), dp(Space.CARD), dp(12))
            isClickable = true
            tapRipple(12)
            setOnClickListener {
                if (selectionMode) {
                    toggleSel(e.id)
                    render()
                } else {
                    currentId = e.id
                    draft = null
                    editSnapshot = ""
                    removedFiles.clear()
                    view = "edit"
                    render()
                }
            }
            setOnLongClickListener {
                if (!selectionMode) {
                    selectionMode = true
                    selectedIds.clear()
                    selectedIds.add(e.id)
                    render()
                    true
                } else false
            }
        }

        // 第一行：勾选框（多选时）+ 标题 + 金额
        val line1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (selectionMode) {
            line1.addView(CheckBox(this).apply {
                isChecked = e.id in selectedIds
                isClickable = false
                layoutParams = LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        }
        // 已报销的整行淡化，一眼看出处理完了
        val dim = e.reimbursed
        line1.addView(tv(e.displayTitle(), Font.HEADLINE, if (dim) Palette.TEXT3 else Palette.TEXT, semibold = true, maxLines = 1).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (e.amount.isNotBlank()) {
            line1.addView(tv(money(e.amount), Font.HEADLINE, if (dim) Palette.TEXT3 else Palette.ACCENT, semibold = true, maxLines = 1).apply {
                setPadding(dp(10), 0, 0, 0)
            })
        }
        row.addView(line1)

        // 第二行：对方/用途/路线 · 日期 · 附件数 …… 报销状态（右列和金额对齐）
        val title = e.displayTitle()
        val meta = mutableListOf<String>()
        if (e.party.isNotBlank() && !title.contains(e.party)) meta.add(e.party)
        if (e.purpose.isNotBlank() && !title.contains(e.purpose)) meta.add(e.purpose)
        if (e.route.isNotBlank()) meta.add(e.route)
        if (meta.isEmpty() && e.note.isNotBlank()) meta.add(e.note.lineSequence().first().take(40))
        if (e.datetime.isNotBlank()) meta.add(e.datetime.take(10))
        if (e.files.isNotEmpty()) meta.add("${e.files.size} 个文件")

        val line2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        line2.addView(tv(meta.joinToString(" · "), Font.FOOTNOTE, Palette.TEXT3, maxLines = 1).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        line2.addView(badge(if (e.reimbursed) "已报销" else "未报销", if (e.reimbursed) Palette.GREEN else Palette.DANGER))
        row.addView(line2)
        return row
    }

    // ------------------------------------------------------------------
    // 导入
    // ------------------------------------------------------------------

    private fun startImport() {
        pickFilesCallback = { uris ->
            val imported = Store.importFiles(this, uris)
            if (imported.isEmpty()) {
                toast("文件复制失败")
                view = "list"
                render()
            } else {
                val created = mutableListOf<Entry>()
                for ((newName, original) in imported) {
                    val e = Entry()
                    e.sourceTitle = original.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                    e.files.add(newName)
                    Store.save(e)
                    created.add(e)
                }
                if (created.size == 1) {
                    // 只导入了一张，直接进编辑页，省得回列表再点一次
                    currentId = created[0].id
                    draft = null
                    editSnapshot = ""
                    removedFiles.clear()
                    view = "edit"
                    render()
                    toast("已导入，请补全开票信息")
                } else {
                    view = "list"
                    render()
                    toast("已导入 ${imported.size} 个文件，请逐条补全开票信息")
                }
            }
        }
        pickFiles.launch("*/*")
    }

    // ------------------------------------------------------------------
    // 编辑页
    // ------------------------------------------------------------------

    private fun buildEdit(header: LinearLayout, c: LinearLayout) {
        if (draft == null) {
            draft = if (currentId.isEmpty()) Entry() else (Store.get(currentId)?.clone() ?: Entry())
            editSnapshot = draft!!.toJson().toString()
        }
        val e = draft!!
        val isNew = currentId.isEmpty()

        header.addView(navBar(
            if (isNew) "新建发票" else "发票详情",
            leftText = "取消",
            onLeft = { requestExitEdit() },
            rightText = "保存",
            onRight = { doSave() }
        ))
        c.addView(spacer(6))
        // ---- 抬头与对方 ----
        c.addView(sectionHeader("基本信息"))
        val basic = cardGroup()
        fHead = editField("公司 / 个人", e.head, wrapLines = 2)
        basic.addRow(formRow("开票抬头", fHead!!))
        fParty = editField("开票方名称", e.party, wrapLines = 2)
        basic.addRow(formRow("对方", fParty!!))
        c.addView(basic)

        // ---- 开票信息 ----
        c.addView(sectionHeader("开票信息"))
        val trip = cardGroup()
        fPurpose = editField("火车 / 打车 / 餐饮", e.purpose, wrapLines = 2)
        trip.addRow(formRow("发票类型", fPurpose!!))
        trip.addRow(valueRow("开票时间", e.datetime, "未选择") { showDateTimePicker(e) })
        val routeParts = e.route.split(" → ", limit = 2).map { it.trim() }
        fRouteStart = editField("出发地", routeParts.getOrNull(0) ?: "")
        fRouteEnd = editField("目的地", routeParts.getOrNull(1) ?: "")
        trip.addRow(routeRow(fRouteStart!!, fRouteEnd!!))
        fAmount = editField("0.00", e.amount, numeric = true)
        trip.addRow(formRow("金额", fAmount!!))

        val reimbRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(Space.ROW_MIN)
            setPadding(dp(Space.CARD), dp(7), dp(Space.CARD), dp(7))
        }
        reimbRow.addView(tv("报销状态", Font.SUBHEAD, Palette.TEXT2, maxLines = 1).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        reimbRow.addView(segmented(listOf("未报销", "已报销"), if (e.reimbursed) 1 else 0) { index ->
            readEditInto(e)
            e.reimbursed = index == 1
            renderEditKeepInputs()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        trip.addRow(reimbRow)
        c.addView(trip)

        // ---- 分类 ----
        c.addView(sectionHeader("分类与备注"))
        val misc = cardGroup()
        fTags = editField("用途分类，逗号隔开，可按标签筛选", e.tags.joinToString(", "), wrapLines = 2)
        misc.addRow(formRow("标签", fTags!!))
        if (e.sourceTitle.isNotBlank()) {
            misc.addRow(infoRow("原文件名", e.sourceTitle))
        }
        val noteBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Space.CARD), dp(10), dp(Space.CARD), dp(10))
        }
        noteBox.addView(tv("备注", Font.FOOTNOTE, Palette.TEXT2))
        fNote = editField("", e.note, multiline = true)
        noteBox.addView(fNote!!)
        misc.addRow(noteBox)
        c.addView(misc)

        // ---- 附件 ----
        c.addView(sectionHeader("附件"))
        c.addView(fileGroup("发票文件", e.files, "files", e))
        c.addView(spacer(10))
        c.addView(fileGroup("行程单", e.extras, "extras", e))

        // ---- 危险操作 ----
        if (!isNew) {
            c.addView(spacer(16))
            val danger = cardGroup()
            val delRow = tv("删除这一条", Font.BODY, Palette.DANGER, semibold = true, align = Gravity.CENTER).apply {
                setPadding(dp(Space.CARD), dp(15), dp(Space.CARD), dp(15))
                isClickable = true
                tapRipple(12)
                setOnClickListener { confirmDelete(e) }
            }
            danger.addView(delRow)
            c.addView(danger)
        }
    }

    private fun editField(
        hint: String,
        value: String,
        numeric: Boolean = false,
        multiline: Boolean = false,
        wrapLines: Int = 1
    ): EditText =
        EditText(this).apply {
            setText(value)
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.BODY)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TEXT3)
            background = null
            when {
                multiline -> {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 3
                    maxLines = 6
                    gravity = Gravity.TOP or Gravity.START
                    setPadding(0, dp(6), 0, dp(6))
                }
                wrapLines > 1 -> {
                    // 长名字（公司全称、税号）让它折行，不要被卡片右边缘切掉。
                    // 注意 setInputType 内部会把控件重置成单行，所以顺序必须放在它之后。
                    inputType = InputType.TYPE_CLASS_TEXT
                    setSingleLine(false)
                    minLines = 1
                    maxLines = wrapLines
                    gravity = Gravity.CENTER_VERTICAL
                    imeOptions = EditorInfo.IME_ACTION_NEXT
                    setPadding(0, dp(14), 0, dp(14))
                }
                else -> {
                    isSingleLine = true
                    inputType = if (numeric) {
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    } else {
                        InputType.TYPE_CLASS_TEXT
                    }
                    imeOptions = EditorInfo.IME_ACTION_NEXT
                    setPadding(0, dp(14), 0, dp(14))
                }
            }
            if (numeric) {
                // 只收数字和一个小数点，最多两位小数，键盘也强制成数字键盘
                keyListener = DigitsKeyListener.getInstance("0123456789.")
                filters = arrayOf(InputFilter { source, start, end, dest, dstart, dend ->
                    val sb = StringBuilder()
                    sb.append(dest, 0, dstart).append(source, start, end).append(dest, dend, dest.length)
                    val s = sb.toString()
                    val dot = s.indexOf('.')
                    when {
                        s.count { it == '.' } > 1 -> ""
                        dot >= 0 && s.length - dot - 1 > 2 -> ""
                        else -> null
                    }
                })
            }
        }

    private fun spacer(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    private fun fileGroup(title: String, names: MutableList<String>, target: String, e: Entry): LinearLayout {
        val group = cardGroup()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(Space.CARD), dp(14), dp(Space.CARD), dp(6))
        }
        header.addView(tv(title, Font.HEADLINE, Palette.TEXT, semibold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(tv(names.size.toString(), Font.SUBHEAD, Palette.TEXT2))
        group.addView(header)

        if (names.isEmpty()) {
            group.addView(tv(
                if (target == "extras") "打车、机票的行程单放这里" else "还没有发票文件",
                Font.FOOTNOTE, Palette.TEXT3
            ).apply { setPadding(dp(Space.CARD), 0, dp(Space.CARD), dp(8)) })
        }

        for (name in names.toList()) {
            val file = Store.file(name)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(Space.CARD), dp(2), dp(4), dp(2))
            }
            row.addView(badge(fileKind(name), if (file == null) Palette.TEXT3 else Palette.BLUE).apply {
                setPadding(dp(6), dp(3), dp(6), dp(3))
            })
            row.addView(tv(
                if (file == null) "$name（文件不见了）" else name,
                Font.FOOTNOTE,
                if (file == null) Palette.TEXT3 else Palette.TEXT,
                maxLines = 1
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(dp(10), 0, dp(6), 0)
            })
            if (file != null) {
                row.addView(textButton("打开", Palette.ACCENT) { openFile(file) })
            }
            row.addView(textButton("移除", Palette.TEXT3) {
                names.remove(name)
                if (!removedFiles.contains(name)) removedFiles.add(name)
                renderEditKeepInputs()
            })
            group.addRow(row)
        }

        group.addRow(tv(
            "＋ 添加" + if (target == "extras") "行程单" else "发票文件",
            Font.BODY, Palette.ACCENT, align = Gravity.CENTER_VERTICAL
        ).apply {
            setPadding(dp(Space.CARD), dp(13), dp(Space.CARD), dp(13))
            isClickable = true
            setOnClickListener {
                pickFilesCallback = { uris ->
                    val added = Store.importFiles(this@MainActivity, uris)
                    if (added.isEmpty()) {
                        toast("文件复制失败")
                    } else {
                        val newNames = added.map { it.first }
                        if (target == "extras") e.extras.addAll(newNames) else e.files.addAll(newNames)
                        renderEditKeepInputs()
                        toast("已添加 ${newNames.size} 个文件")
                    }
                }
                pickFiles.launch("*/*")
            }
        }, insetDp = Space.CARD)
        return group
    }

    /** 发票类型：点一下从列表里选，不再是一排小按钮。 */
    /** 卡片式对话框：跟随深浅色主题，标题在左、按钮在右下，和系统弹窗的排版一致。 */
    private fun showSheet(
        title: String,
        content: View,
        positive: String? = null,
        onPositive: (() -> Unit)? = null
    ): Dialog {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Palette.CARD, 16)
            setPadding(dp(20), dp(18), dp(20), dp(8))
        }
        panel.addView(tv(title, Font.HEADLINE, Palette.TEXT, semibold = true))
        panel.addView(spacer(8))
        panel.addView(content)

        fun sheetButton(text: String, color: Int, bold: Boolean, action: () -> Unit): TextView =
            tv(text, Font.BODY, color, semibold = bold, align = Gravity.CENTER).apply {
                minimumWidth = dp(64)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                isClickable = true
                tapRipple(8)
                setOnClickListener { action() }
            }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(6), 0, 0)
        }
        btnRow.addView(sheetButton("取消", Palette.TEXT2, false) { dialog.dismiss() })
        if (positive != null && onPositive != null) {
            btnRow.addView(sheetButton(positive, Palette.ACCENT, true) {
                dialog.dismiss()
                onPositive()
            })
        }
        panel.addView(btnRow)

        dialog.setContentView(panel)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
        return dialog
    }

    /** 开票时间：滚轮依次选 年 → 月 → 日 → 时 → 分，和常见软件的日期选择一致。 */
    private fun showDateTimePicker(e: Entry) {
        val cal = Calendar.getInstance()
        Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})[ T](\\d{1,2}):(\\d{2})").find(e.datetime.trim())?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            val h = m.groupValues[4].toIntOrNull()
            val mi = m.groupValues[5].toIntOrNull()
            if (y != null && mo != null && d != null && h != null && mi != null) {
                cal.set(y, mo - 1, d, h, mi, 0)
            }
        }

        fun wheel(min: Int, max: Int, value: Int, two: Boolean = false): NumberPicker =
            NumberPicker(this).apply {
                minValue = min
                maxValue = max
                this.value = value.coerceIn(min, max)
                wrapSelectorWheel = true
                if (two) setFormatter(NumberPicker.Formatter { v -> String.format(Locale.US, "%02d", v) })
                descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            }

        val yearP = wheel(cal.get(Calendar.YEAR) - 10, cal.get(Calendar.YEAR) + 5, cal.get(Calendar.YEAR))
        val monthP = wheel(1, 12, cal.get(Calendar.MONTH) + 1, two = true)
        val dayP = wheel(1, 31, cal.get(Calendar.DAY_OF_MONTH), two = true)
        val hourP = wheel(0, 23, cal.get(Calendar.HOUR_OF_DAY), two = true)
        val minuteP = wheel(0, 59, cal.get(Calendar.MINUTE), two = true)

        fun syncDays() {
            val maxDay = YearMonth.of(yearP.value, monthP.value).lengthOfMonth()
            dayP.maxValue = maxDay
            if (dayP.value > maxDay) dayP.value = maxDay
        }
        syncDays()
        yearP.setOnValueChangedListener { _, _, _ -> syncDays() }
        monthP.setOnValueChangedListener { _, _, _ -> syncDays() }

        fun labelRow(vararg text: String): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                for (t in text) addView(tv(t, Font.CAP1, Palette.TEXT3, align = Gravity.CENTER).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
            }

        fun pickerRow(vararg pickers: NumberPicker): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                for (p in pickers) addView(p, LinearLayout.LayoutParams(0, dp(190), 1f))
            }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), 0)
        }
        box.addView(labelRow("年", "月", "日", "时", "分"))
        box.addView(pickerRow(yearP, monthP, dayP, hourP, minuteP))

        showSheet("开票时间", box, "确定") {
            readEditInto(e)
            e.datetime = String.format(
                Locale.US, "%04d-%02d-%02d %02d:%02d",
                yearP.value, monthP.value, dayP.value, hourP.value, minuteP.value
            )
            renderEditKeepInputs()
        }
    }

    private fun renderEditKeepInputs() {
        draft?.let { readEditInto(it) }
        render()
    }

    private fun readEditInto(e: Entry) {
        fHead?.let { e.head = it.text.toString() }
        fParty?.let { e.party = it.text.toString() }
        fPurpose?.let { e.purpose = it.text.toString() }
        val routeFrom = fRouteStart?.text.toString().trim()
        val routeTo = fRouteEnd?.text.toString().trim()
        e.route = when {
            routeFrom.isNotEmpty() && routeTo.isNotEmpty() -> "$routeFrom → $routeTo"
            else -> routeFrom + routeTo
        }
        fAmount?.let { e.amount = it.text.toString() }
        fTags?.let {
            e.tags = it.text.toString().split(',', '，')
                .map { t -> t.trim() }.filter { t -> t.isNotEmpty() }.toMutableList()
        }
        fNote?.let { e.note = it.text.toString() }
    }

    private fun doSave() {
        val e = draft ?: return
        readEditInto(e)
        if (!e.amountLooksValid()) toast("金额不是数字，统计时按 0 算")
        // 金额统一成两位小数，列表和详情页显示才一致（46.8 -> 46.80）
        if (e.amount.isNotBlank() && e.amountLooksValid()) {
            e.amount = String.format(Locale.US, "%.2f", e.amount.toDouble())
        }
        e.files = e.files.filter { !removedFiles.contains(it) }.toMutableList()
        e.extras = e.extras.filter { !removedFiles.contains(it) }.toMutableList()
        Store.save(e)
        for (name in removedFiles) Store.file(name)?.delete()
        removedFiles.clear()
        hideKeyboard(window.decorView)
        draft = null
        currentId = ""
        editSnapshot = ""
        view = "list"
        render()
        toast("已保存")
    }

    private fun requestExitEdit() {
        val e = draft
        if (e == null) {
            backToList()
            return
        }
        readEditInto(e)
        val changed = e.toJson().toString() != editSnapshot
        val blankNew = currentId.isEmpty() && !e.hasFieldContent()
        if (!changed || blankNew) {
            backToList()
            return
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("还有没保存的修改")
            .setMessage("这一页填的内容还没保存，离开就丢了。")
            .setPositiveButton("保存") { _, _ -> doSave() }
            .setNegativeButton("放弃修改") { _, _ -> backToList() }
            .setNeutralButton("继续编辑", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Palette.ACCENT)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Palette.DANGER)
        }
        dialog.show()
    }

    private fun backToList() {
        hideKeyboard(window.decorView)
        draft = null
        currentId = ""
        editSnapshot = ""
        removedFiles.clear()
        view = "list"
        render()
    }

    private fun confirmDelete(e: Entry) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("删除这一条？")
            .setMessage("发票文件和行程单会一起删掉，删了就找不回来。")
            .setPositiveButton("删除") { _, _ ->
                Store.delete(e)
                backToList()
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Palette.DANGER)
        }
        dialog.show()
    }

    private fun openFile(file: File) {
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (e: Exception) {
            toast("打不开这个文件")
            return
        }
        val name = file.name.lowercase(Locale.getDefault())
        // MIME 要给准：乱用 */* 的话，系统会列出「软件包安装程序」这类不相干的候选
        val type = when {
            name.endsWith(".pdf") -> "application/pdf"
            name.endsWith(".ofd") -> "application/ofd"
            name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") ||
                name.endsWith(".webp") || name.endsWith(".heic") -> "image/*"
            name.endsWith(".xml") -> "text/xml"
            name.endsWith(".zip") -> "application/zip"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("没有能打开这类文件的应用")
        }
    }

    // ------------------------------------------------------------------
    // 设置页
    // ------------------------------------------------------------------

    private fun buildSettings(header: LinearLayout, c: LinearLayout) {
        header.addView(navBar("设置", leftText = "‹ 返回", onLeft = { view = "list"; render() }))
        c.addView(spacer(6))

        c.addView(sectionHeader("备份与恢复"))
        val backup = cardGroup()
        backup.addRow(valueRow("导出备份", "生成 ZIP 文件") { exportBackup() })
        backup.addRow(valueRow("恢复备份", "从 ZIP 恢复") {
            importCallback = { uri ->
                when (val n = Backup.import(this, uri)) {
                    in 0..Int.MAX_VALUE -> {
                        toast("已恢复 $n 条")
                        view = "list"
                        render()
                    }
                    -2 -> toast("备份版本对不上")
                    else -> toast("恢复失败，原有数据已保留")
                }
            }
            openDoc.launch(arrayOf("application/zip", "*/*"))
        })
        c.addView(backup)

        c.addView(sectionHeader("关于"))
        val about = cardGroup()
        about.addRow(valueRow("数据位置", "Documents/发票本/") { view = "data"; render() })
        about.addRow(infoRow("版本", "1.3 · GPL-3.0 开源，无付费组件"))
        c.addView(about)
    }

    private fun exportBackup() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())
        saveCallback = { uri -> toast(if (Backup.export(this, uri)) "备份完成" else "备份失败") }
        createDoc.launch("发票本备份-$stamp.zip")
    }

    // ------------------------------------------------------------------
    // 数据文件页（设置里「数据位置」点进来）
    // ------------------------------------------------------------------

    /** 让用户直接看到、打开 Documents/发票本 里的东西，不用自己去文件管理器里翻。 */
    private fun buildDataFiles(header: LinearLayout, c: LinearLayout) {
        header.addView(navBar("数据文件", leftText = "‹ 返回", onLeft = { view = "settings"; render() }))
        c.addView(spacer(6))

        if (!Store.hasPermission(this)) {
            c.addView(emptyState("▤", "还没有权限", "开启「所有文件访问权限」后才能读写数据文件夹。"))
            c.addView(LinearLayout(this).apply {
                setPadding(dp(Space.SCREEN), dp(8), dp(Space.SCREEN), 0)
                addView(filledButton("去开启权限") { openAllFilesSettings() }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            })
            return
        }
        Store.ensure()

        c.addView(sectionHeader("存放位置"))
        val loc = cardGroup()
        loc.addRow(infoRow("文件夹", Store.root.absolutePath))
        loc.addRow(valueRow("文件管理器", "打开这个文件夹") { openRootInFileManager() })
        c.addView(loc)

        // ---- 附件（可直接打开）----
        fun nameRow(name: String, sub: String, onClick: (() -> Unit)?): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(Space.ROW_MIN)
                setPadding(dp(Space.CARD), dp(10), dp(Space.CARD), dp(10))
                if (onClick != null) {
                    isClickable = true
                    tapRipple(8)
                    setOnClickListener { onClick() }
                }
            }
            row.addView(tv(name, Font.BODY, Palette.TEXT, maxLines = 1).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(tv(sub, Font.FOOTNOTE, Palette.TEXT3, maxLines = 1).apply {
                setPadding(dp(10), 0, 0, 0)
            })
            if (onClick != null) row.addView(tv("›", Font.TITLE3, Palette.TEXT3).apply { setPadding(dp(8), 0, 0, 0) })
            return row
        }

        val fileList = (Store.filesDir.listFiles { f -> f.isFile } ?: emptyArray())
            .sortedByDescending { it.lastModified() }
        c.addView(sectionHeader("附件（${fileList.size}）"))
        val filesCard = cardGroup()
        if (fileList.isEmpty()) {
            filesCard.addRow(infoRow("暂无附件", "导入的发票会出现在这里"))
        } else {
            for (f in fileList.take(200)) {
                filesCard.addRow(nameRow(f.name, humanSize(f.length())) { openFile(f) })
            }
        }
        c.addView(filesCard)

        // ---- 条目记录（只读展示，显示的是你填的标题和时间）----
        val all = Store.listEntries()
        c.addView(sectionHeader("条目记录（${all.size}）"))
        val entriesCard = cardGroup()
        if (all.isEmpty()) {
            entriesCard.addRow(infoRow("暂无记录", "保存过发票后会出现"))
        } else {
            for (e in all.take(200)) {
                val whenText = e.datetime.let { if (it.length >= 16) it.substring(5) else it }
                entriesCard.addRow(nameRow(
                    e.displayTitle(),
                    whenText.ifBlank { "未填时间" },
                    null
                ))
            }
        }
        c.addView(entriesCard)
    }

    private fun humanSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /** 让系统文件管理直接停在 Documents/发票本；实在不行就把路径复制好，粘贴过去就能到。 */
    private fun openRootInFileManager() {
        val authority = "com.android.externalstorage.documents"
        val docUri = DocumentsContract.buildDocumentUri(authority, "primary:Documents/" + Store.root.name)
        val rootUri = DocumentsContract.buildRootUri(authority, "primary")

        fun folderIntent(): Intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            // 文件管理是独立应用：用「新文档任务」的方式打开，它每次都会按我们给的路径新建一个界面，
            // 不会沿用上次停在哪个目录；返回时也是直接回到本应用
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }

        val tries = mutableListOf<Intent>()
        // 1) 系统自带的文件（DocumentsUI）：指名打开，省得弹「用什么打开」让用户挑
        tries += folderIntent().apply { setPackage("com.android.documentsui") }
        tries += folderIntent().apply { setPackage("com.google.android.documentsui") }
        // 2) 其它机型的文件管理：给一个根 + 直接定位到这个文件夹（Android 8 起支持）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            tries += Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(rootUri, DocumentsContract.Root.MIME_TYPE_ITEM)
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, docUri)
            }
        }
        // 3) 交给系统去挑一个能打开的
        tries += folderIntent()
        tries += Intent(Intent.ACTION_VIEW).apply { setDataAndType(docUri, "*/*") }

        for (intent in tries) {
            try {
                startActivity(intent)
                return
            } catch (e: Exception) {
                // 换下一种
            }
        }
        // 4) 都不行：把路径放进剪贴板，用户在文件管理器里粘贴就能到
        copyToClipboard(Store.root.absolutePath)
        toast("这台手机不支持直接跳转，文件夹路径已复制，粘贴到文件管理器即可打开")
    }

    private fun copyToClipboard(text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("发票本文件夹", text))
        } catch (e: Exception) {
            // 忽略
        }
    }

    // ------------------------------------------------------------------
    // 权限引导
    // ------------------------------------------------------------------

    private fun permissionView(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Palette.BG)
        setPadding(dp(32), dp(32), dp(32), dp(40))
        addView(tv("▤", 54f, Palette.TEXT3, align = Gravity.CENTER))
        addView(tv("发票本", Font.TITLE1, Palette.TEXT, semibold = true, align = Gravity.CENTER).apply {
            setPadding(0, dp(16), 0, 0)
        })
        addView(tv(
            "发票文件存在手机公共的 Documents/发票本 里，\n需要「所有文件访问权限」才能读写。\n软件不联网、不上传，数据只在这台手机上。",
            Font.SUBHEAD, Palette.TEXT2, align = Gravity.CENTER
        ).apply {
            setPadding(0, dp(12), 0, dp(28))
            setLineSpacing(dp(5).toFloat(), 1f)
        })
        addView(filledButton("去开启权限") { openAllFilesSettings() }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addView(textButton("已开启，继续", Palette.TEXT2) {
            if (Store.hasPermission(this@MainActivity)) {
                Store.init(this@MainActivity)
                uiBuilt = true
                render()
            } else {
                toast("权限还没开，再试一次")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })
    }

    private fun openAllFilesSettings() {
        try {
            startActivity(Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION").apply {
                data = Uri.parse("package:$packageName")
            })
        } catch (e: Exception) {
            try {
                startActivity(Intent("android.settings.MANAGE_EXTERNAL_STORAGE"))
            } catch (e2: Exception) {
                toast("找不到权限设置，请到系统设置里手动开启")
            }
        }
    }
}
