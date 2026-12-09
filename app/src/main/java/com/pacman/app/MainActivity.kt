package com.pacman.app

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val W = 19
private const val H = 21
private const val U = 16

private val MAZE = arrayOf(
    "###################",
    "#........#........#",
    "#o##.###.#.###.##o#",
    "#.................#",
    "#.##.#.#####.#.##.#",
    "#....#...#...#....#",
    "####.### # ###.####",
    "   #.#       #.#   ",
    "####.# ##-## #.####",
    "    .  #GGG#  .    ",
    "####.# ##### #.####",
    "   #.#       #.#   ",
    "####.# ##### #.####",
    "#........#........#",
    "#.##.###.#.###.##.#",
    "#o.#.....P.....#.o#",
    "##.#.#.#####.#.#.##",
    "#....#...#...#....#",
    "#.######.#.######.#",
    "#.................#",
    "###################"
)

private val DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(-1, 0), intArrayOf(0, -1))
private val NAMES = arrayOf(
    "Bot automático", "Invencible", "Fantasmas asustados",
    "Velocidad x2", "Congelar fantasmas", "Imán de puntos", "Atravesar paredes"
)

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        setContentView(Game(this))
    }
}

private class Ghost(val id: Int, val color: Int) {
    var x = 0; var y = 0; var dx = 0; var dy = 0
    var st = 0      // 0 espera, 1 saliendo, 2 normal, 3 comido, 4 entrando
    var wait = 0; var sp = 2; var fr = false
}

private class Game(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val prefs = ctx.getSharedPreferences("pac", Context.MODE_PRIVATE)
    private val tp = IntArray(W * H)
    private val dots = IntArray(W * H)
    private val ghosts = arrayOf(
        Ghost(0, 0xFFFF0000.toInt()), Ghost(1, 0xFFFFB8FF.toInt()),
        Ghost(2, 0xFF00FFFF.toInt()), Ghost(3, 0xFFFFB852.toInt())
    )
    private var px = 0; private var py = 0; private var pdx = 0; private var pdy = 0
    private var ndx = 0; private var ndy = 0; private var ldx = 1; private var ldy = 0
    private var spd = 2
    private var score = 0; private var hi = prefs.getInt("hi", 0)
    private var lives = 3; private var level = 1; private var dotsLeft = 0
    private var t = 0; private var ready = 0; private var dead = 0; private var clear = 0
    private var over = false; private var fright = 0; private var combo = 0
    private val opt = BooleanArray(NAMES.size)
    private val knob = FloatArray(NAMES.size)
    private var menu = false; private var anim = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var ts = 1f; private var ox = 0f; private var oy = 0f
    private var bmp: Bitmap? = null
    private var last = SystemClock.uptimeMillis(); private var acc = 0f
    private var sx = 0f; private var sy = 0f; private var multi = false

    init {
        for (y in 0 until H) for (x in 0 until W) {
            tp[y * W + x] = when (MAZE[y][x]) { '#' -> 1; '-' -> 4; 'G' -> 5; else -> 0 }
        }
        fillDots(); resetPos()
    }

    private fun tpAt(tx: Int, ty: Int): Int =
        if (ty < 0 || ty >= H) 1 else tp[ty * W + ((tx % W) + W) % W]

    private fun fillDots() {
        dotsLeft = 0
        for (i in 0 until W * H) {
            dots[i] = when (MAZE[i / W][i % W]) { '.' -> 1; 'o' -> 2; else -> 0 }
            if (dots[i] > 0) dotsLeft++
        }
    }

    private fun resetPos() {
        px = 9 * U; py = 15 * U; pdx = 0; pdy = 0; ndx = 0; ndy = 0; ldx = 1; ldy = 0; spd = 2
        val sp = arrayOf(intArrayOf(9, 7, 2, 0), intArrayOf(9, 9, 0, 90), intArrayOf(8, 9, 0, 300), intArrayOf(10, 9, 0, 540))
        for (i in 0..3) {
            val g = ghosts[i]
            g.x = sp[i][0] * U; g.y = sp[i][1] * U; g.st = sp[i][2]; g.wait = sp[i][3]
            g.dx = if (i == 0) -1 else 0; g.dy = 0; g.sp = 2; g.fr = false
        }
        fright = 0; combo = 0; ready = 120
    }

    private fun restart() {
        score = 0; lives = 3; level = 1; over = false; fillDots(); resetPos()
    }

    // ---------------- lógica ----------------
    private fun tick() {
        t++
        if (over) return
        if (clear > 0) { clear--; if (clear == 0) { level++; fillDots(); resetPos() }; return }
        if (dead > 0) {
            dead--
            if (dead == 0) { if (lives <= 0) { over = true; prefs.edit().putInt("hi", hi).apply() } else resetPos() }
            return
        }
        if (ready > 0) { ready--; return }
        movePac(); eat()
        if (opt[2]) ghosts.forEach { if (it.st == 2) it.fr = true }
        if (!opt[4]) ghosts.forEach { moveGhost(it) }
        if (fright > 0 && !opt[2]) {
            fright--
            if (fright == 0) ghosts.forEach { it.fr = false }
        }
        collide()
        if (dotsLeft == 0) clear = 150
    }

    private fun canP(tx: Int, ty: Int) = if (opt[6]) ty in 1 until H - 1 else tpAt(tx, ty) == 0

    private fun movePac() {
        val center = px % U == 0 && py % U == 0
        if (center) {
            spd = if (opt[3]) 4 else 2
            if (opt[0]) botThink()
        }
        if ((ndx != 0 || ndy != 0) && ndx == -pdx && ndy == -pdy) { pdx = ndx; pdy = ndy }
        if (center) {
            val tx = px / U; val ty = py / U
            if ((ndx != 0 || ndy != 0) && canP(tx + ndx, ty + ndy)) { pdx = ndx; pdy = ndy }
            if (!canP(tx + pdx, ty + pdy)) { pdx = 0; pdy = 0 }
        }
        if (pdx != 0 || pdy != 0) { ldx = pdx; ldy = pdy }
        px += pdx * spd; py += pdy * spd
        if (px <= -U) px += W * U
        if (px >= W * U) px -= W * U
    }

    private fun eat() {
        val tx = ((px + 8) / U) % W; val ty = (py + 8) / U
        val r = if (opt[5]) 2 else 0
        for (yy in ty - r..ty + r) for (xx in tx - r..tx + r) {
            if (yy !in 0 until H) continue
            val i = yy * W + ((xx % W) + W) % W
            if (dots[i] == 0) continue
            if (dots[i] == 2) {
                score += 50; fright = max(120, (8 - level) * 60); combo = 0
                ghosts.forEach { if (it.st == 2) { it.fr = true; it.dx = -it.dx; it.dy = -it.dy } }
            } else score += 10
            dots[i] = 0; dotsLeft--
        }
        if (score > hi) hi = score
    }

    private fun target(g: Ghost): IntArray {
        if (g.st == 3) return intArrayOf(9, 7)
        val ptx = ((px + 8) / U) % W; val pty = (py + 8) / U
        if (t % 1620 < 420) return when (g.id) {
            0 -> intArrayOf(W - 2, 1); 1 -> intArrayOf(1, 1)
            2 -> intArrayOf(W - 2, H - 2); else -> intArrayOf(1, H - 2)
        }
        return when (g.id) {
            0 -> intArrayOf(ptx, pty)
            1 -> intArrayOf(ptx + 4 * ldx, pty + 4 * ldy)
            2 -> {
                val bx = (ghosts[0].x + 8) / U; val by = (ghosts[0].y + 8) / U
                intArrayOf(2 * (ptx + 2 * ldx) - bx, 2 * (pty + 2 * ldy) - by)
            }
            else -> {
                val gx = (g.x + 8) / U; val gy = (g.y + 8) / U
                val dd = (gx - ptx) * (gx - ptx) + (gy - pty) * (gy - pty)
                if (dd > 64) intArrayOf(ptx, pty) else intArrayOf(1, H - 2)
            }
        }
    }

    private fun moveGhost(g: Ghost) {
        when (g.st) {
            0 -> { if (g.wait > 0) g.wait-- else g.st = 1; return }
            1 -> {
                if (g.x < 9 * U) g.x += 2 else if (g.x > 9 * U) g.x -= 2
                else if (g.y > 7 * U) g.y -= 2
                else { g.st = 2; g.dx = -1; g.dy = 0; g.sp = 2 }
                return
            }
            4 -> {
                g.y += 4
                if (g.y >= 9 * U) { g.y = 9 * U; g.st = 0; g.wait = 40; g.fr = false }
                return
            }
        }
        if (g.x % U == 0 && g.y % U == 0) {
            val tx = g.x / U; val ty = g.y / U
            g.sp = if (g.st == 3) 4 else if (g.fr) 1 else 2
            if (g.st == 3 && tx == 9 && ty == 7) { g.st = 4; g.dx = 0; g.dy = 0; return }
            val opts = ArrayList<IntArray>()
            for (dd in DIRS) {
                if ((g.dx != 0 || g.dy != 0) && dd[0] == -g.dx && dd[1] == -g.dy) continue
                if (tpAt(tx + dd[0], ty + dd[1]) == 0) opts.add(dd)
            }
            if (opts.isEmpty()) { g.dx = -g.dx; g.dy = -g.dy }
            else {
                val pick: IntArray
                if (g.fr && g.st == 2) pick = opts.random()
                else {
                    val tg = target(g)
                    var bd = Int.MAX_VALUE; var bp = opts[0]
                    for (o in opts) {
                        val ax = tx + o[0] - tg[0]; val ay = ty + o[1] - tg[1]
                        val v = ax * ax + ay * ay
                        if (v < bd) { bd = v; bp = o }
                    }
                    pick = bp
                }
                g.dx = pick[0]; g.dy = pick[1]
            }
        }
        g.x += g.dx * g.sp; g.y += g.dy * g.sp
        if (g.x <= -U) g.x += W * U
        if (g.x >= W * U) g.x -= W * U
    }

    private fun collide() {
        for (g in ghosts) {
            if (g.st != 2) continue
            if (abs(g.x - px) < 11 && abs(g.y - py) < 11) {
                if (g.fr) {
                    g.st = 3; g.fr = false; combo = min(combo + 1, 4); score += 100 * (1 shl combo)
                    if (score > hi) hi = score
                } else if (!opt[1]) { dead = 100; lives--; return }
            }
        }
    }

    // ---------------- bot ----------------
    private fun dotDist(sx: Int, sy: Int): Int {
        val dist = IntArray(W * H) { -1 }
        val q = IntArray(W * H); var h = 0; var e = 0
        q[e++] = sy * W + sx; dist[sy * W + sx] = 0
        while (h < e) {
            val c = q[h++]
            if (dots[c] > 0) return dist[c]
            val cx = c % W; val cy = c / W
            for (dd in DIRS) {
                val nx = ((cx + dd[0]) % W + W) % W; val ny = cy + dd[1]
                if (tpAt(nx, ny) != 0) continue
                val ni = ny * W + nx
                if (dist[ni] < 0) { dist[ni] = dist[c] + 1; q[e++] = ni }
            }
        }
        return 999
    }

    private fun botThink() {
        val tx = px / U; val ty = py / U
        var best = Int.MAX_VALUE; var bd: IntArray? = null
        for (dd in DIRS) {
            val nx = ((tx + dd[0]) % W + W) % W; val ny = ty + dd[1]
            if (tpAt(nx, ny) != 0) continue
            var sc = dotDist(nx, ny)
            if ((pdx != 0 || pdy != 0) && dd[0] == -pdx && dd[1] == -pdy) sc += 3
            for (g in ghosts) {
                if (g.st != 2) continue
                val gd = abs((g.x + 8) / U - nx) + abs((g.y + 8) / U - ny)
                if (g.fr) { if (gd < 8) sc -= (8 - gd) * 3 }
                else if (gd <= 1) sc += 2000 else if (gd <= 4) sc += (5 - gd) * 25
            }
            if (sc < best) { best = sc; bd = dd }
        }
        if (bd != null) { ndx = bd[0]; ndy = bd[1] }
    }

    // ---------------- dibujo ----------------
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return
        ts = min(w / W.toFloat(), h / (H + 5f))
        ox = (w - ts * W) / 2f; oy = (h - ts * H) / 2f
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        fun isW(x: Int, y: Int) = x in 0 until W && y in 0 until H && tp[y * W + x] == 1
        for (pass in 0..1) {
            p.color = if (pass == 0) 0xFF2121DE.toInt() else Color.BLACK
            p.strokeWidth = ts * (if (pass == 0) 0.62f else 0.28f)
            for (y in 0 until H) for (x in 0 until W) {
                if (!isW(x, y)) continue
                val cx = ox + (x + 0.5f) * ts; val cy = oy + (y + 0.5f) * ts
                c.drawPoint(cx, cy, p)
                if (isW(x + 1, y)) c.drawLine(cx, cy, cx + ts, cy, p)
                if (isW(x, y + 1)) c.drawLine(cx, cy, cx, cy + ts, p)
            }
        }
        p.color = 0xFFFFB8FF.toInt(); p.strokeWidth = ts * 0.22f; p.strokeCap = Paint.Cap.BUTT
        c.drawLine(ox + 9 * ts, oy + 8.5f * ts, ox + 10 * ts, oy + 8.5f * ts, p)
        bmp = b
    }

    private fun pos(v: Int, o: Float) = o + (v / U.toFloat() + 0.5f) * ts

    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, al: Paint.Align,
                    tf: Typeface = mono) {
        paint.style = Paint.Style.FILL; paint.color = col; paint.textSize = size; paint.textAlign = al
        paint.typeface = tf
        c.drawText(s, x, y, paint)
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        acc += min(now - last, 50L).toFloat(); last = now
        if (!menu && anim < 0.02f) { while (acc >= 16.67f) { tick(); acc -= 16.67f } } else acc = 0f
        anim += ((if (menu) 1f else 0f) - anim) * 0.2f
        for (i in knob.indices) knob[i] += ((if (opt[i]) 1f else 0f) - knob[i]) * 0.3f

        c.drawColor(Color.BLACK)
        bmp?.let { c.drawBitmap(it, 0f, 0f, null) }
        paint.style = Paint.Style.FILL; paint.color = 0xFFFFB8AE.toInt()
        for (i in 0 until W * H) {
            if (dots[i] == 0) continue
            val cx = ox + (i % W + 0.5f) * ts; val cy = oy + (i / W + 0.5f) * ts
            if (dots[i] == 1) c.drawCircle(cx, cy, ts * 0.1f, paint)
            else if ((t / 15) % 2 == 0) c.drawCircle(cx, cy, ts * 0.3f, paint)
        }
        drawPac(c)
        for (g in ghosts) drawGhost(c, g)

        val hs = ts * 0.8f
        txt(c, "1UP", ox + ts, oy - 1.7f * ts, hs, Color.WHITE, Paint.Align.LEFT)
        txt(c, "$score", ox + ts, oy - 0.7f * ts, hs, Color.WHITE, Paint.Align.LEFT)
        txt(c, "HIGH SCORE", width / 2f, oy - 1.7f * ts, hs, Color.WHITE, Paint.Align.CENTER)
        txt(c, "$hi", width / 2f, oy - 0.7f * ts, hs, Color.WHITE, Paint.Align.CENTER)
        txt(c, "LV $level", ox + W * ts - ts, oy - 0.7f * ts, hs, 0xFFFFB8AE.toInt(), Paint.Align.RIGHT)
        paint.color = 0xFFFFE600.toInt()
        for (i in 0 until max(lives, 0)) {
            val cx = ox + (1.5f + i * 1.6f) * ts; val cy = oy + (H + 1.2f) * ts
            c.drawArc(RectF(cx - ts * 0.6f, cy - ts * 0.6f, cx + ts * 0.6f, cy + ts * 0.6f), 215f, 290f, true, paint)
        }
        val my = pos(0, oy) + 11 * ts + ts * 0.3f
        if (ready > 0 && !over) txt(c, "READY!", width / 2f, my, hs, 0xFFFFE600.toInt(), Paint.Align.CENTER)
        if (over) {
            txt(c, "GAME OVER", width / 2f, my, hs, 0xFFFF0000.toInt(), Paint.Align.CENTER)
            txt(c, "toca para reiniciar", width / 2f, my + ts * 3.4f, hs * 0.7f, Color.WHITE, Paint.Align.CENTER)
        }
        drawMenu(c)
        postInvalidateOnAnimation()
    }

    private fun drawPac(c: Canvas) {
        val cx = pos(px, ox); val cy = pos(py, oy); val r = ts * 0.48f
        paint.style = Paint.Style.FILL; paint.color = 0xFFFFE600.toInt()
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        if (dead > 0) { c.drawArc(rect, 270f, 360f * dead / 100f, true, paint); return }
        val m = if (pdx == 0 && pdy == 0) 12f else 5f + 35f * abs(sin(t * 0.35f))
        val rot = if (ldx < 0) 180f else if (ldy > 0) 90f else if (ldy < 0) 270f else 0f
        c.drawArc(rect, rot + m, 360f - 2 * m, true, paint)
    }

    private fun drawGhost(c: Canvas, g: Ghost) {
        val cx = pos(g.x, ox); val cy = pos(g.y, oy); val r = ts * 0.47f
        val scared = g.fr && g.st == 2
        paint.style = Paint.Style.FILL
        if (g.st != 3 && g.st != 4) {
            paint.color = if (scared) {
                if (fright < 120 && !opt[2] && (t / 10) % 2 == 0) Color.WHITE else 0xFF2121FF.toInt()
            } else g.color
            val p = Path()
            p.moveTo(cx - r, cy + r); p.lineTo(cx - r, cy)
            p.arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f)
            p.lineTo(cx + r, cy + r)
            val w = 2 * r / 3
            for (i in 0..2) {
                p.lineTo(cx + r - w * i - w / 2, cy + r - r * 0.3f)
                p.lineTo(cx + r - w * (i + 1), cy + r)
            }
            p.close(); c.drawPath(p, paint)
        }
        val ey = cy - r * 0.2f
        if (scared) {
            paint.color = 0xFFFFC0A0.toInt()
            c.drawCircle(cx - r * 0.35f, ey, r * 0.13f, paint); c.drawCircle(cx + r * 0.35f, ey, r * 0.13f, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = ts * 0.08f
            c.drawLine(cx - r * 0.5f, cy + r * 0.4f, cx + r * 0.5f, cy + r * 0.4f, paint)
        } else {
            paint.color = Color.WHITE
            c.drawCircle(cx - r * 0.38f, ey, r * 0.3f, paint); c.drawCircle(cx + r * 0.38f, ey, r * 0.3f, paint)
            paint.color = 0xFF2121DE.toInt()
            val fx = g.dx * r * 0.14f; val fy = g.dy * r * 0.14f
            c.drawCircle(cx - r * 0.38f + fx, ey + fy, r * 0.15f, paint)
            c.drawCircle(cx + r * 0.38f + fx, ey + fy, r * 0.15f, paint)
        }
    }

    // ---------------- mod menu estilo iPhone ----------------
    private fun mix(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
    )

    private fun rr(c: Canvas, l: Float, tp: Float, r: Float, b: Float, rad: Float, col: Int) {
        paint.style = Paint.Style.FILL; paint.color = col
        c.drawRoundRect(l, tp, r, b, rad, rad, paint)
    }

    private fun drawMenu(c: Canvas) {
        if (anim < 0.01f) return
        val w = width.toFloat(); val h = height.toFloat(); val n = NAMES.size
        val rowH = 52 * d; val sheetH = 68 * d + n * rowH + 94 * d
        val top = h - sheetH * anim
        paint.style = Paint.Style.FILL; paint.color = Color.argb((130 * anim).toInt(), 0, 0, 0)
        c.drawRect(0f, 0f, w, h, paint)
        rr(c, 0f, top, w, h + 40 * d, 24 * d, 0xF2161618.toInt())
        rr(c, w / 2 - 18 * d, top + 8 * d, w / 2 + 18 * d, top + 13 * d, 3 * d, 0x59FFFFFF)
        txt(c, "Mod Menu", w / 2, top + 42 * d, 17 * d, Color.WHITE, Paint.Align.CENTER, Typeface.DEFAULT_BOLD)
        val lt = top + 68 * d
        rr(c, 16 * d, lt, w - 16 * d, lt + n * rowH, 14 * d, 0xFF2C2C2E.toInt())
        for (i in 0 until n) {
            val y = lt + i * rowH
            paint.typeface = Typeface.DEFAULT; paint.textAlign = Paint.Align.LEFT
            paint.style = Paint.Style.FILL; paint.color = Color.WHITE; paint.textSize = 16 * d
            c.drawText(NAMES[i], 32 * d, y + rowH / 2 + 5.5f * d, paint)
            if (i > 0) { paint.color = 0xFF3A3A3C.toInt(); c.drawRect(32 * d, y, w - 16 * d, y + 0.7f * d, paint) }
            val tr = w - 30 * d; val tl = tr - 51 * d; val ty = y + (rowH - 31 * d) / 2
            rr(c, tl, ty, tr, ty + 31 * d, 15.5f * d, mix(0xFF39393D.toInt(), 0xFF34C759.toInt(), knob[i]))
            paint.color = Color.WHITE
            c.drawCircle(tl + 15.5f * d + 20 * d * knob[i], ty + 15.5f * d, 13.5f * d, paint)
        }
        val bt = lt + n * rowH + 16 * d
        rr(c, 16 * d, bt, w - 16 * d, bt + 50 * d, 14 * d, 0xFF0A84FF.toInt())
        txt(c, "Listo", w / 2, bt + 31 * d, 17 * d, Color.WHITE, Paint.Align.CENTER, Typeface.DEFAULT_BOLD)
    }

    private fun menuTap(x: Float, y: Float) {
        if (anim < 0.5f) return
        val h = height.toFloat(); val n = NAMES.size; val rowH = 52 * d
        val top = h - (68 * d + n * rowH + 94 * d); val lt = top + 68 * d
        val bt = lt + n * rowH + 16 * d
        if (y < top) { menu = false; return }
        if (y in lt..(lt + n * rowH)) {
            val i = ((y - lt) / rowH).toInt().coerceIn(0, n - 1)
            opt[i] = !opt[i]
            if (i == 2 && !opt[2] && fright == 0) ghosts.forEach { it.fr = false }
        } else if (y in bt..(bt + 50 * d)) menu = false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y; multi = false }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; if (e.pointerCount == 2) menu = !menu }
            MotionEvent.ACTION_MOVE -> if (!menu && !multi && e.pointerCount == 1) {
                val dx = e.x - sx; val dy = e.y - sy
                if (max(abs(dx), abs(dy)) > 24 * d) {
                    if (abs(dx) > abs(dy)) { ndx = if (dx > 0) 1 else -1; ndy = 0 }
                    else { ndy = if (dy > 0) 1 else -1; ndx = 0 }
                    sx = e.x; sy = e.y
                }
            }
            MotionEvent.ACTION_UP -> if (!multi) { if (menu) menuTap(e.x, e.y) else if (over) restart() }
        }
        return true
    }
} 
