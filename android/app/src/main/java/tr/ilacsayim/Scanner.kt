package tr.ilacsayim

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import zxingcpp.BarcodeReader

/** Tam ekran yerel tarayıcı: CameraX önizleme + ML Kit karekod okuma. */
@SuppressLint("ViewConstructor")
class Scanner(
    ctx: Context,
    private val owner: LifecycleOwner,
    /** Okunan kodları web uygulamasına verir, sonuç (JSON) geri döner. */
    private val send: (JSONArray, (String?) -> Unit) -> Unit,
    private val onClose: () -> Unit,
    private val onNew: () -> Unit,
) : FrameLayout(ctx) {

    private val preview = PreviewView(ctx)
    private val marks = Marks(ctx)
    private val hNew = TextView(ctx)
    private val hTot = TextView(ctx)
    private val hSee = TextView(ctx)
    private val hList = TextView(ctx)
    private val torch = Button(ctx)
    private val modeBtn = Button(ctx)
    /** 0: otomatik (ikisi de), 1: beyaz zemin (yalnız normal), 2: siyah zemin (yalnız ters renkli) */
    @Volatile private var mode = ctx.getSharedPreferences("scan", Context.MODE_PRIVATE).getInt("zemin", 0)

    private fun showMode() {
        modeBtn.text = when (mode) {
            1 -> "Karekod zemini: BEYAZ (değiştirmek için dokunun)"
            2 -> "Karekod zemini: SİYAH (değiştirmek için dokunun)"
            else -> "Karekod zemini: OTOMATİK (değiştirmek için dokunun)"
        }
        if (mode == 2) { modeBtn.setBackgroundColor(Color.BLACK); modeBtn.setTextColor(Color.WHITE) }
        else if (mode == 1) { modeBtn.setBackgroundColor(Color.WHITE); modeBtn.setTextColor(Color.BLACK) }
        else { modeBtn.setBackgroundColor(0xFF555555.toInt()); modeBtn.setTextColor(Color.WHITE) }
    }
    private var controller: LifecycleCameraController? = null
    private var scanner: BarcodeScanner? = null
    private val exec = Executors.newSingleThreadExecutor()
    private var busy = false
    private var torchOn = false
    var isOpen = false; private set

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        preview.scaleType = PreviewView.ScaleType.FIT_CENTER
        addView(preview, LayoutParams(-1, -1))
        addView(marks, LayoutParams(-1, -1))

        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xCC000000.toInt())
            val pd = dp(12f).toInt(); setPadding(pd, pd, pd, pd)
            gravity = Gravity.CENTER_VERTICAL
        }
        fun stat(tv: TextView, label: String): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            tv.setTextColor(Color.WHITE); tv.textSize = 30f; tv.typeface = Typeface.DEFAULT_BOLD; tv.text = "0"
            addView(tv)
            addView(TextView(ctx).apply { text = label; setTextColor(0xCCFFFFFF.toInt()); textSize = 13f })
            setPadding(0, 0, dp(24f).toInt(), 0)
        }
        top.addView(stat(hNew, "yeni"))
        top.addView(stat(hTot, "toplam"))
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        torch.text = "Flaş"
        torch.setOnClickListener { toggleTorch() }
        modeBtn.setOnClickListener {
            mode = (mode + 1) % 3
            ctx.getSharedPreferences("scan", Context.MODE_PRIVATE).edit().putInt("zemin", mode).apply()
            showMode(); marks.clear(); invHist.clear(); applyExposure()
        }
        top.addView(torch)
        val close = Button(ctx).apply { text = "Kapat"; setOnClickListener { close() } }
        top.addView(close)
        addView(top, LayoutParams(-1, -2, Gravity.TOP))

        val bot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            val pd = dp(12f).toInt(); setPadding(pd, pd, pd, pd)
        }
        hSee.setTextColor(Color.WHITE); hSee.textSize = 15f
        hList.setTextColor(0xFFBBF7D0.toInt()); hList.textSize = 14f
        bot.addView(modeBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f).toInt() })
        bot.addView(hSee); bot.addView(hList)
        addView(bot, LayoutParams(-1, -2, Gravity.BOTTOM))
        visibility = GONE
    }

    fun open(linear: Boolean) {
        if (isOpen) return
        isOpen = true
        visibility = VISIBLE
        hNew.text = "0"; hSee.text = "Karekodları ekrana sığdırın. Birden fazla kutu aynı anda okunur."; hList.text = ""
        torchOn = false; torch.text = "Flaş"
        marks.clear(); showMode()

        val fm = mutableListOf(Barcode.FORMAT_DATA_MATRIX)
        if (linear) fm += listOf(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_CODE_128)
        val opts = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(fm[0], *fm.drop(1).toIntArray())
            .build()
        val sc = BarcodeScanning.getClient(opts)
        scanner = sc
        zx = try {
            BarcodeReader().apply {
                options.formats = if (linear) setOf(BarcodeReader.Format.DATA_MATRIX, BarcodeReader.Format.EAN_13,
                    BarcodeReader.Format.EAN_8, BarcodeReader.Format.CODE_128) else setOf(BarcodeReader.Format.DATA_MATRIX)
                options.tryHarder = true
                options.tryRotate = linear
                options.tryInvert = false
                options.tryDownscale = true
                options.maxNumberOfSymbols = 50
                options.textMode = BarcodeReader.TextMode.PLAIN
            }
        } catch (_: Throwable) { null }
        zxN = try {
            BarcodeReader().apply {
                options.formats = setOf(BarcodeReader.Format.DATA_MATRIX)
                options.tryHarder = true
                options.tryRotate = true // telefon dik tutulunca kamera görüntüsü yan gelir
                options.tryInvert = false
                options.tryDownscale = true
                options.maxNumberOfSymbols = 50
                options.textMode = BarcodeReader.TextMode.PLAIN
            }
        } catch (_: Throwable) { null }
        invHist.clear(); expSet = null

        val c = LifecycleCameraController(context)
        c.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        c.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
            .build()
        c.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        c.isTapToFocusEnabled = true
        val ml = MlKitAnalyzer(listOf(sc), CameraController.COORDINATE_SYSTEM_VIEW_REFERENCED,
            ContextCompat.getMainExecutor(context)) { result ->
            val now = System.currentTimeMillis()
            val found = (result.getValue(sc) ?: emptyList()).mapNotNull { b ->
                b.rawValue?.takeIf { it.isNotEmpty() }?.let { Found(it, b.format, b.boundingBox?.let { r -> RectF(r) }) }
            }.toMutableList()
            // Ters renkli ve ML Kit'in çözemediği karekodlar ayrı geçişlerde okunur
            lastNormal = found.toList(); normAt = now
            if (now - invAt < 600) invFound.forEach { f -> if (found.none { it.raw == f.raw }) found += f }
            handle(found)
        }
        c.setImageAnalysisAnalyzer(exec, object : ImageAnalysis.Analyzer {
            private var sensorToTarget: Matrix? = null
            private var frame = 0
            override fun getDefaultTargetResolution(): Size? = ml.defaultTargetResolution
            override fun getTargetCoordinateSystem(): Int = ml.targetCoordinateSystem
            override fun updateTransform(matrix: Matrix?) { sensorToTarget = matrix?.let { Matrix(it) }; ml.updateTransform(matrix) }
            override fun analyze(p: ImageProxy) {
                frame++
                val m = mode
                if (m != 1 && !invBusy.get()) {
                    try { invertedPass(p, sc, sensorToTarget) } catch (_: Exception) { invBusy.set(false) }
                }
                if (m != 2 && !normBusy.get()) {
                    try { normalPass(p, sensorToTarget) } catch (_: Exception) { normBusy.set(false) }
                }
                if (m == 2) p.close() else ml.analyze(p)
            }
        })
        c.bindToLifecycle(owner)
        preview.controller = c
        controller = c
        c.torchState.observe(owner) { s ->
            torch.visibility = if (c.cameraInfo?.hasFlashUnit() == false) GONE else VISIBLE
            torchOn = s == 1
            torch.text = if (torchOn) "Flaş açık" else "Flaş"
            applyExposure()
        }
    }

    data class Found(val raw: String, val format: Int, val box: RectF?)

    /** Siyah zeminde beyaz baskı aşırı parlayıp karekodun hücreleri birbirine karışmasın diye pozlamayı biraz düşürür. */
    private var expSet: Int? = null
    private fun applyExposure() {
        val c = controller ?: return
        try {
            val st = c.cameraInfo?.exposureState ?: return
            if (!st.isExposureCompensationSupported) return
            val step = st.exposureCompensationStep.toFloat()
            val r = st.exposureCompensationRange
            val want = if (mode == 2 && step > 0f) (-1f / step).roundToInt().coerceIn(r.lower, r.upper) else 0
            if (expSet == want) return
            expSet = want
            c.cameraControl?.setExposureCompensationIndex(want)
        } catch (_: Exception) {}
    }

    /** zxing-cpp: ters renkli karekodlarda ML Kit'ten daha iyi, aynı karede birden fazla kodu okur. */
    @Volatile private var zx: BarcodeReader? = null
    private var zxBmp: Bitmap? = null
    private var zxBuf: ByteArray? = null
    private var invN = 0
    /** Son okunan ters renkli kodlar: her kare kodların hepsini bulamadığı için kısa süre birlikte tutulur. */
    private val invHist = java.util.concurrent.ConcurrentHashMap<String, Pair<Found, Long>>()

    private val invExec = Executors.newSingleThreadExecutor()
    private val invBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var invFound: List<Found> = emptyList()
    @Volatile private var invAt = 0L
    /** Beyaz zeminde ikinci okuyucu: noktalı/kaymış püskürtme baskılı karekodları ML Kit çözemeyebiliyor. */
    @Volatile private var zxN: BarcodeReader? = null
    private var zxNBmp: Bitmap? = null
    private var zxNBuf: ByteArray? = null
    private var normLast = 0L
    private val normExec = Executors.newSingleThreadExecutor()
    private val normBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastNormal: List<Found> = emptyList()
    private var normAt = 0L

    companion object {
        /** Parlaklığı ters çevirir ve kontrastı artırır (koyu zemin beyaza, beyaz baskı siyaha). */
        val LUT = ByteArray(256) { y ->
            val v = 255 - y
            (((v - 50) * 255) / 170).coerceIn(0, 255).toByte()
        }
    }

    /** Görüntünün parlaklığını ters çevirip (Y düzlemi) ikinci kez okur. ImageProxy kapanmadan önce kopyalanır. */
    private fun invertedPass(p: ImageProxy, sc: BarcodeScanner, sensorToTarget: Matrix?) {
        val w = p.width; val h = p.height
        val plane = p.planes[0]
        val buf = plane.buffer.duplicate(); buf.rewind()
        val rs = plane.rowStride; val ps = plane.pixelStride
        val nv = ByteArray(w * h * 3 / 2)
        val row = ByteArray(rs)
        val reader = zx
        var bmp = zxBmp
        if (reader != null && (bmp == null || bmp.width != w || bmp.height != h)) {
            bmp = try { Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8) } catch (_: Throwable) { null }
            zxBmp = bmp; zxBuf = bmp?.let { ByteArray(it.rowBytes * h) }
        }
        val zb = if (reader != null && bmp != null) zxBuf else null
        val rb = bmp?.rowBytes ?: 0
        // Her iki karede bir beyaz baskı 2x2 inceltilir: parlayıp birbirine yapışan noktalar (hücreler) ayrılır
        val thin = (++invN and 1) == 1
        val cur = IntArray(w); val prev = IntArray(w)
        for (y in 0 until h) {
            buf.position(y * rs)
            val n = minOf(rs, buf.remaining())
            buf.get(row, 0, n)
            for (x in 0 until w) cur[x] = row[x * ps].toInt() and 0xff
            if (thin) {
                for (x in 0 until w) {
                    val x1 = if (x + 1 < w) x + 1 else x
                    var m = minOf(cur[x], cur[x1])
                    if (y > 0) m = minOf(m, prev[x], prev[x1])
                    prev[x] = cur[x]; cur[x] = m
                }
            }
            val o = y * w
            for (x in 0 until w) nv[o + x] = LUT[cur[x]]
            if (zb != null) {
                val zo = y * rb
                for (x in 0 until w) zb[zo + x] = (255 - cur[x]).toByte()
            }
        }
        if (zb != null) bmp!!.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(zb))
        java.util.Arrays.fill(nv, w * h, nv.size, 128.toByte())
        val toView = bufferToView(p, sensorToTarget)
        invBusy.set(true)
        invExec.execute {
            try {
                val res = com.google.android.gms.tasks.Tasks.await(
                    sc.process(InputImage.fromByteArray(nv, w, h, 0, InputImage.IMAGE_FORMAT_NV21)))
                val got = res.mapNotNull { b ->
                    val raw = b.rawValue ?: return@mapNotNull null
                    if (raw.isEmpty()) return@mapNotNull null
                    val r = b.boundingBox?.let { RectF(it) }
                    if (r != null && toView != null) toView.mapRect(r)
                    Found(raw, b.format, if (toView != null) r else null)
                }.toMutableList()
                if (zb != null && reader != null) {
                    try {
                        reader.read(bmp!!).forEach { z ->
                            val raw = z.text ?: return@forEach
                            if (raw.isEmpty() || z.error != null || got.any { it.raw == raw }) return@forEach
                            got += Found(raw, zxFmt(z.format), zxBox(z.position, toView))
                        }
                    } catch (_: Throwable) {}
                }
                publish(got)
            } catch (_: Exception) {
            } finally { invBusy.set(false) }
        }
    }

    /** Tampon (döndürülmemiş) koordinatlarından ekran koordinatlarına. */
    private fun bufferToView(p: ImageProxy, sensorToTarget: Matrix?): Matrix? = sensorToTarget?.let { st ->
        val inv = Matrix()
        if (Matrix(p.imageInfo.sensorToBufferTransformMatrix).invert(inv)) { inv.postConcat(st); inv } else null
    }

    private fun zxBox(q: BarcodeReader.Position, toView: Matrix?): RectF? {
        if (toView == null) return null
        val pts = floatArrayOf(q.topLeft.x.toFloat(), q.topLeft.y.toFloat(), q.topRight.x.toFloat(), q.topRight.y.toFloat(),
            q.bottomRight.x.toFloat(), q.bottomRight.y.toFloat(), q.bottomLeft.x.toFloat(), q.bottomLeft.y.toFloat())
        toView.mapPoints(pts)
        return RectF(minOf(pts[0], pts[2], pts[4], pts[6]), minOf(pts[1], pts[3], pts[5], pts[7]),
            maxOf(pts[0], pts[2], pts[4], pts[6]), maxOf(pts[1], pts[3], pts[5], pts[7]))
    }

    /** Ek geçişlerin bulduklarını kısa süre birlikte tutar ve ML Kit'i beklemeden işler. */
    private fun publish(got: List<Found>) {
        val now = System.currentTimeMillis()
        got.forEach { invHist[it.raw] = it to now }
        invHist.entries.removeIf { now - it.value.second > 900 }
        invFound = invHist.values.map { it.first }
        invAt = now
        if (invFound.isEmpty() && mode == 2) post { if (isOpen) marks.decay() }
        if (invFound.isNotEmpty()) post {
            if (!isOpen) return@post
            val all = invFound.toMutableList()
            if (System.currentTimeMillis() - normAt < 600) lastNormal.forEach { f -> if (all.none { it.raw == f.raw }) all += f }
            handle(all)
        }
    }

    /** Görüntüyü olduğu gibi (renk çevirmeden) zxing-cpp ile de okur. ImageProxy kapanmadan önce kopyalanır. */
    private fun normalPass(p: ImageProxy, sensorToTarget: Matrix?) {
        val reader = zxN ?: return
        val now = System.currentTimeMillis()
        if (now - normLast < 150) return // işlemciyi yormasın, ML Kit yavaşlamasın
        normLast = now
        val w = p.width; val h = p.height
        var bmp = zxNBmp
        if (bmp == null || bmp.width != w || bmp.height != h) {
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            zxNBmp = bmp; zxNBuf = ByteArray(bmp.rowBytes * h)
        }
        val out = zxNBuf ?: return
        val rb = bmp!!.rowBytes
        val plane = p.planes[0]
        val buf = plane.buffer.duplicate(); buf.rewind()
        for (y in 0 until h) {
            buf.position(y * plane.rowStride)
            buf.get(out, y * rb, minOf(w, buf.remaining())) // Y düzleminde pixelStride her zaman 1'dir
        }
        bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(out))
        val toView = bufferToView(p, sensorToTarget)
        val target: Bitmap = bmp
        normBusy.set(true)
        normExec.execute {
            try {
                val got = reader.read(target).mapNotNull { z ->
                    val raw = z.text
                    if (raw.isNullOrEmpty() || z.error != null) null else Found(raw, zxFmt(z.format), zxBox(z.position, toView))
                }
                if (got.isNotEmpty() && mode != 2) publish(got)
            } catch (_: Throwable) {
            } finally { normBusy.set(false) }
        }
    }

    /** İki okuyucu aynı kodu baştaki/sondaki ayraç (GS) farkıyla verebilir: ekranda iki kez sayılmasın. */
    private fun sameKey(raw: String) = raw.removePrefix("]d2").trim { it <= ' ' }

    private fun zxFmt(f: BarcodeReader.Format) = when (f) {
        BarcodeReader.Format.EAN_13 -> Barcode.FORMAT_EAN_13
        BarcodeReader.Format.EAN_8 -> Barcode.FORMAT_EAN_8
        BarcodeReader.Format.CODE_128 -> Barcode.FORMAT_CODE_128
        else -> Barcode.FORMAT_DATA_MATRIX
    }

    private fun fmtName(f: Int) = when (f) {
        Barcode.FORMAT_DATA_MATRIX -> "DataMatrix"
        Barcode.FORMAT_EAN_13 -> "EAN13"
        Barcode.FORMAT_EAN_8 -> "EAN8"
        Barcode.FORMAT_CODE_128 -> "Code128"
        Barcode.FORMAT_QR_CODE -> "QRCode"
        else -> "DataMatrix"
    }

    private fun handle(found: List<Found>) {
        if (!isOpen) return
        val list = found.distinctBy { sameKey(it.raw) }
        if (list.isEmpty()) { marks.decay(); return }
        if (busy) return
        busy = true
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.raw).put("f", fmtName(it.format))) }
        send(arr) { res ->
            busy = false
            if (!isOpen || res == null) return@send
            try {
                val o = JSONObject(res)
                val st = o.getJSONArray("s")
                val ex = o.optJSONArray("e")
                val now = System.currentTimeMillis()
                var nNew = 0
                val fresh = mutableListOf<Marks.M>()
                list.forEachIndexed { i, b ->
                    val s = st.optString(i)
                    if (s == "new") nNew++
                    val box = b.box ?: return@forEachIndexed
                    if (s == "new" || s == "dup" || s == "past") fresh += Marks.M(RectF(box), s == "new", now, b.raw, ex?.optString(i) ?: "", s == "past")
                }
                marks.set(fresh)
                val seen = maxOf(fresh.size, list.size)
                hNew.text = o.optInt("n").toString()
                hTot.text = o.optInt("tot").toString()
                val nOld = (0 until st.length()).count { st.optString(it) == "dup" }
                val nNewSeen = (0 until st.length()).count { st.optString(it) == "new" }
                val nPast = (0 until st.length()).count { st.optString(it) == "past" }
                hSee.text = if (seen > 0) "Ekranda $seen karekod: $nNewSeen yeni, $nOld önceden sayılmış" +
                    (if (nPast > 0) ", $nPast tarihi geçmiş (sayılmadı)" else "")
                else "Karekod tanınmadı, biraz yaklaştırın."
                val last = o.optJSONArray("last")
                if (last != null) hList.text = (0 until last.length()).joinToString("\n") { last.optString(it) }
                if (nNew > 0) onNew()
            } catch (_: Exception) {
            }
        }
    }

    private fun toggleTorch() {
        val c = controller ?: return
        c.enableTorch(!torchOn)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        try { controller?.enableTorch(false) } catch (_: Exception) {}
        controller?.torchState?.removeObservers(owner)
        controller?.clearImageAnalysisAnalyzer()
        controller?.unbind()
        preview.controller = null
        controller = null
        scanner?.close(); scanner = null
        zx = null; zxN = null; invHist.clear(); expSet = null
        busy = false
        marks.clear()
        visibility = GONE
        onClose()
    }

    /** Karekodların üzerine yeşil/turuncu kutular çizer. */
    class Marks(ctx: Context) : View(ctx) {
        data class M(val r: RectF, val ok: Boolean, val t: Long, val k: String, val exp: String = "", val past: Boolean = false)

        private var ms = listOf<M>()
        private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f }
        private val fl = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 36f; typeface = Typeface.DEFAULT_BOLD }

        fun set(fresh: List<M>) {
            val now = System.currentTimeMillis()
            val keep = ms.filter { now - it.t < 700 && fresh.none { f -> f.k == it.k } }
            ms = fresh + keep; invalidate()
        }

        fun decay() {
            val now = System.currentTimeMillis()
            val n = ms.filter { now - it.t < 700 }
            if (n.size != ms.size) { ms = n; invalidate() }
        }

        fun clear() { ms = listOf(); invalidate() }

        override fun onDraw(c: Canvas) {
            for (m in ms) {
                val warn = m.exp == "gecti" || m.exp == "yakin"
                val col = if (warn) 0xFFDC2626.toInt() else if (m.ok) 0xFF22C55E.toInt() else 0xFFF59E0B.toInt()
                val r = RectF(m.r); val pad = maxOf(10f, r.width() * 0.12f); r.inset(-pad, -pad)
                fl.color = if (warn) 0x40DC2626 else if (m.ok) 0x3822C55E else 0x2EF59E0B
                st.color = col
                c.drawRoundRect(r, 14f, 14f, fl); c.drawRoundRect(r, 14f, 14f, st)
                val lab = (if (m.ok) "✓ Sayıldı" else if (m.past) "SAYILMADI" else "Zaten sayılmış") +
                    (if (m.exp == "gecti") " · SKT geçmiş" else if (m.exp == "yakin") " · SKT yakın" else "")
                val tw = tx.measureText(lab) + 20
                val ly = if (r.top - 48 < 0) r.bottom + 4 else r.top - 48
                fl.color = col
                c.drawRect(r.left, ly, r.left + tw, ly + 44, fl)
                tx.color = if (warn) Color.WHITE else Color.BLACK
                c.drawText(lab, r.left + 10, ly + 34, tx)
            }
        }
    }
}
