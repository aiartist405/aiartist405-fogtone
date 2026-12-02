package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.widget.TextView
import kotlin.math.abs

/** A font the user can pick. System fonts and variable fonts support any weight. */
class FontOption(
    val id: String,
    val name: String,
    val system: String? = null,
    val variable: String? = null,
    val statics: Map<Int, String>? = null,
    val file: String? = null
) {
    val hasWeights: Boolean get() = system != null || variable != null || statics != null
}

object Fonts {
    val ALL = listOf(
        FontOption("sys_sans", "Roboto", system = "sans-serif"),
        FontOption(
            "poppins", "Poppins", statics = mapOf(
                300 to "fonts/Poppins-Light.ttf",
                400 to "fonts/Poppins-Regular.ttf",
                600 to "fonts/Poppins-SemiBold.ttf",
                700 to "fonts/Poppins-Bold.ttf",
                900 to "fonts/Poppins-Black.ttf"
            )
        ),
        FontOption("montserrat", "Montserrat", variable = "fonts/Montserrat-VF.ttf"),
        FontOption("oswald", "Oswald", variable = "fonts/Oswald-VF.ttf"),
        FontOption("bebas", "Bebas Neue", file = "fonts/BebasNeue-Regular.ttf"),
        FontOption("anton", "Anton", file = "fonts/Anton-Regular.ttf"),
        FontOption("playfair", "Playfair", variable = "fonts/PlayfairDisplay-VF.ttf"),
        FontOption("abril", "Abril Fatface", file = "fonts/AbrilFatface-Regular.ttf"),
        FontOption("cinzel", "Cinzel", variable = "fonts/Cinzel-VF.ttf"),
        FontOption("italiana", "Italiana", file = "fonts/Italiana-Regular.ttf"),
        FontOption("sys_serif", "Serif", system = "serif"),
        FontOption("sys_mono", "Mono", system = "monospace"),
        FontOption("sys_cursive", "Handwriting", system = "cursive"),
        FontOption("greatvibes", "Great Vibes", file = "fonts/GreatVibes-Regular.ttf"),
        FontOption("allura", "Allura", file = "fonts/Allura-Regular.ttf"),
        FontOption("parisienne", "Parisienne", file = "fonts/Parisienne-Regular.ttf"),
        FontOption("sacramento", "Sacramento", file = "fonts/Sacramento-Regular.ttf"),
        FontOption("pacifico", "Pacifico", file = "fonts/Pacifico-Regular.ttf"),
        FontOption("dancing", "Dancing Script", variable = "fonts/DancingScript-VF.ttf")
    )

    private val cache = HashMap<String, Typeface>()

    fun option(id: String): FontOption = ALL.firstOrNull { it.id == id } ?: ALL[0]

    fun get(ctx: Context, id: String, weight: Int): Typeface {
        val f = option(id)
        val key = "${f.id}/$weight"
        cache[key]?.let { return it }
        val tf = try {
            build(ctx, f, weight)
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
        cache[key] = tf
        return tf
    }

    private fun build(ctx: Context, f: FontOption, weight: Int): Typeface {
        val sys = f.system
        val variable = f.variable
        val statics = f.statics
        val file = f.file
        return when {
            sys != null -> {
                val base = Typeface.create(sys, Typeface.NORMAL)
                if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight, false)
                else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            }
            variable != null -> Typeface.Builder(ctx.assets, variable)
                .setFontVariationSettings("'wght' $weight")
                .build() ?: Typeface.createFromAsset(ctx.assets, variable)
            statics != null -> {
                val best = statics.keys.minByOrNull { abs(it - weight) } ?: 400
                Typeface.createFromAsset(ctx.assets, statics[best] ?: statics.values.first())
            }
            file != null -> Typeface.createFromAsset(ctx.assets, file)
            else -> Typeface.DEFAULT
        }
    }

    fun weightName(w: Int): String = when {
        w <= 150 -> "Thin"
        w <= 250 -> "Extra light"
        w <= 350 -> "Light"
        w <= 450 -> "Regular"
        w <= 550 -> "Medium"
        w <= 650 -> "Semi-bold"
        w <= 750 -> "Bold"
        w <= 850 -> "Extra bold"
        else -> "Black"
    }
}

/** Metallic finishes used for icons and (optionally) the date/month/time text. */
object Finish {
    val OPTIONS = listOf(
        "gold" to "Gold",
        "rose" to "Rose gold",
        "champagne" to "Champagne",
        "bronze" to "Bronze",
        "silver" to "Silver"
    )
    private val POS = floatArrayOf(0f, 0.22f, 0.45f, 0.62f, 0.82f, 1f)

    private fun stops(id: String): IntArray = when (id) {
        "rose" -> intArrayOf(0xFF7E4E40.toInt(), 0xFFCF9580.toInt(), 0xFFF8D6C6.toInt(), 0xFFB37663.toInt(), 0xFFE9B7A2.toInt(), 0xFF744839.toInt())
        "champagne" -> intArrayOf(0xFF9C845F.toInt(), 0xFFE3CFA8.toInt(), 0xFFFFF3DA.toInt(), 0xFFCDB48C.toInt(), 0xFFEEDDBB.toInt(), 0xFF96805C.toInt())
        "bronze" -> intArrayOf(0xFF4E3018.toInt(), 0xFFA86E3B.toInt(), 0xFFE7B47F.toInt(), 0xFF8A5A2E.toInt(), 0xFFC98E55.toInt(), 0xFF553519.toInt())
        "silver" -> intArrayOf(0xFF5A5C60.toInt(), 0xFFA9ADB3.toInt(), 0xFFF3F4F6.toInt(), 0xFF8D9096.toInt(), 0xFFD5D7DA.toInt(), 0xFF56585C.toInt())
        else -> intArrayOf(0xFF6E4F1F.toInt(), 0xFFC9A257.toInt(), 0xFFF7E3A8.toInt(), 0xFFB38A3E.toInt(), 0xFFE9CB7C.toInt(), 0xFF7E5C27.toInt())
    }

    fun isFinish(id: String) = OPTIONS.any { it.first == id }

    fun shader(id: String, x0: Float, y0: Float, x1: Float, y1: Float): Shader =
        LinearGradient(x0, y0, x1, y1, stops(id), POS, Shader.TileMode.CLAMP)
}

/** Text colours: plain colours plus the metallic finishes. */
object TextColors {
    val SOLID = mapOf(
        "ink" to 0xFF15120E.toInt(),
        "black" to 0xFF000000.toInt(),
        "cream" to 0xFFF3E6CF.toInt(),
        "white" to 0xFFFFFFFF.toInt()
    )
    val OPTIONS = listOf(
        "ink" to "Ink", "black" to "Black", "cream" to "Cream", "white" to "White"
    ) + Finish.OPTIONS
}

object Buttons {
    val STYLES = listOf("black" to "Black", "smoke" to "Smoke", "glass" to "Glass", "none" to "No button")
    val SHAPES = listOf("rounded" to "Rounded", "squircle" to "Squircle", "circle" to "Circle", "square" to "Square")

    fun background(style: String, shape: String, sizePx: Int, strokePx: Int): Drawable {
        val gd = GradientDrawable()
        if (shape == "circle") {
            gd.shape = GradientDrawable.OVAL
        } else {
            gd.cornerRadius = sizePx * when (shape) {
                "squircle" -> 0.36f
                "square" -> 0.14f
                else -> 0.26f
            }
        }
        gd.orientation = GradientDrawable.Orientation.TOP_BOTTOM
        when (style) {
            "smoke" -> {
                gd.colors = intArrayOf(0xFF47443F.toInt(), 0xFF1A1917.toInt())
                gd.setStroke(strokePx, 0x22FFFFFF)
            }
            "glass" -> {
                gd.colors = intArrayOf(0x40FFFFFF, 0x14FFFFFF)
                gd.setStroke(strokePx, 0x33FFFFFF)
            }
            "none" -> gd.colors = intArrayOf(0x00000000, 0x00000000)
            else -> {
                gd.colors = intArrayOf(0xFF161514.toInt(), 0xFF050505.toInt())
                gd.setStroke(strokePx, 0x1CFFFFFF)
            }
        }
        return RippleDrawable(ColorStateList.valueOf(0x33F3D4A4), gd, null)
    }
}

/** Every customisable setting, its default, and the presets. */
object Look {
    val STR = mapOf(
        "date_font" to "sys_sans", "date_color" to "ink",
        "month_font" to "sys_cursive", "month_color" to "gold", "month_format" to "full_lower",
        "time_font" to "sys_sans", "time_color" to "ink", "time_format" to "phone",
        "clock_align" to "left",
        "dock_align" to "right", "dock_layout" to "4x2",
        "dock2_layout" to "4x1", "dock2_align" to "spread", "dock2_place" to "below",
        "day_format" to "full_title", "day_font" to "sys_sans", "day_color" to "ink", "day_pos" to "above",
        "apps_title_font" to "month", "apps_title_color" to "gold", "apps_head_font" to "sys_sans",
        "apps_head_color" to "gold", "apps_label_font" to "sys_sans", "apps_label_color" to "cream",
        "icon_finish" to "gold", "button_style" to "black", "button_shape" to "rounded",
        "tone_style" to "fog", "apps_btn_style" to "pill", "swipe_up" to "widgets", "widget_frame" to "none",
        "dock_glass" to "off", "dock2_glass" to "glass", "dock2_tiles" to "theme",
        "lock_mode" to "scene", "lock_place" to "Dewsbury", "lock_force" to "auto", "lock_time" to "auto"
    )
    val INT = mapOf(
        "date_weight" to 700, "date_size" to 88,
        "month_size" to 46, "month_tilt" to -7, "month_dx" to -30, "month_dy" to 26,
        "time_weight" to 600, "time_size" to 34, "time_gap" to 0,
        "clock_top" to 9, "clock_dx" to 0,
        "dock_raise" to 0, "dock_size" to 46, "dock_gap" to 5, "icon_scale" to 58,
        "dock2_size" to 52, "dock2_gap" to 6, "dock2_raise" to 0, "dock_dx" to 0, "dock2_dx" to 0,
        "day_weight" to 600, "day_size" to 24, "day_gap" to 2,
        "apps_title_size" to 40, "apps_head_size" to 18, "apps_head_weight" to 500, "apps_label_size" to 12,
        "tone" to 100, "apps_btn_size" to 100, "motion_strength" to 60, "motion_speed" to 100, "frame_thick" to 9, "dock_glass_pad" to 8, "lock_strength" to 100, "dock_glass_clear" to 20, "dock2_glass_clear" to 20,
        "gnav_size" to 22, "gnav_height" to 48, "gnav_bg" to 30, "gnav_spread" to 62, "gnav_lift" to 0
    )
    val BOOL = mapOf(
        "date_zero" to true, "time_ampm" to true, "label_show" to true,
        "touch_ripple" to true, "touch_water" to true, "touch_haptic" to true,
        "dock2_show" to true, "day_show" to true, "news_big" to true, "apps_btn_show" to true,
        "motion_on" to true, "motion_clouds" to true, "motion_leaves" to true, "motion_gold" to true, "motion_shine" to true, "lock_text" to true,
        "gnav_show" to true, "gnav_glow" to true, "gnav_kb_hide" to true
    )

    // Never crash on a setting stored with an unexpected type: fall back to the default.
    fun s(p: SharedPreferences, k: String): String =
        try { p.getString(k, null) } catch (e: ClassCastException) { null } ?: STR[k] ?: ""

    fun i(p: SharedPreferences, k: String): Int =
        try { p.getInt(k, INT[k] ?: 0) } catch (e: ClassCastException) { INT[k] ?: 0 }

    fun b(p: SharedPreferences, k: String): Boolean =
        try { p.getBoolean(k, BOOL[k] ?: false) } catch (e: ClassCastException) { BOOL[k] ?: false }

    fun reset(p: SharedPreferences) {
        val ed = p.edit()
        (STR.keys + INT.keys + BOOL.keys).forEach { ed.remove(it) }
        ed.apply()
    }

    class Preset(val name: String, val about: String, val values: Map<String, Any>)

    val PRESETS = listOf(
        Preset(
            "Misty sepia", "The original foggy forest look",
            mapOf(
                "tone_style" to "fog", "date_color" to "ink", "month_color" to "gold", "time_color" to "ink",
                "icon_finish" to "gold", "button_style" to "black"
            )
        ),
        Preset(
            "Black & gold", "Dark photo, metallic gold everything",
            mapOf(
                "tone_style" to "noir", "date_color" to "gold", "month_color" to "gold", "time_color" to "gold",
                "icon_finish" to "gold", "button_style" to "black"
            )
        ),
        Preset(
            "Rose noir", "Dark photo with rose-gold accents",
            mapOf(
                "tone_style" to "noir", "date_color" to "rose", "month_color" to "rose", "time_color" to "rose",
                "icon_finish" to "rose", "button_style" to "black"
            )
        ),
        Preset(
            "Silver mist", "Black-and-white fog with silver icons",
            mapOf(
                "tone_style" to "mono", "date_color" to "black", "month_color" to "silver", "time_color" to "black",
                "icon_finish" to "silver", "button_style" to "black"
            )
        ),
        Preset(
            "Champagne", "Soft, light and warm",
            mapOf(
                "tone_style" to "fog", "date_color" to "ink", "month_color" to "champagne", "time_color" to "ink",
                "icon_finish" to "champagne", "button_style" to "smoke"
            )
        )
    )

    fun applyPreset(p: SharedPreferences, preset: Preset) {
        val ed = p.edit()
        for ((k, v) in preset.values) {
            when (v) {
                is String -> ed.putString(k, v)
                is Int -> ed.putInt(k, v)
                is Boolean -> ed.putBoolean(k, v)
            }
        }
        ed.apply()
    }
}


/** Solid colours, or a metal finish (gold, rose…) re-shaded whenever the text changes size. */
fun paintText(tv: TextView, id: String) {
    val solid = TextColors.SOLID[id]
    if (solid != null) {
        tv.paint.shader = null
        tv.setTextColor(solid)
        tv.setTag(R.id.tag_finish, null)
        return
    }
    tv.setTextColor(0xFFFFFFFF.toInt())
    val first = tv.getTag(R.id.tag_finish_listener) == null
    tv.setTag(R.id.tag_finish, id)
    val shade = {
        val f = tv.getTag(R.id.tag_finish) as? String
        if (f != null && tv.width > 0 && tv.height > 0) {
            tv.paint.shader = Finish.shader(f, 0f, 0f, tv.width.toFloat(), tv.height.toFloat())
            tv.invalidate()
        }
    }
    if (first) {
        tv.setTag(R.id.tag_finish_listener, true)
        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> shade() }
    }
    shade()
}

/** The page title font ("my apps", "today's news"): its own choice, or the month font. */
fun pageTitleFont(ctx: Context, prefs: SharedPreferences, monthFont: Typeface): Typeface {
    val tf = Look.s(prefs, "apps_title_font")
    return if (tf == "month") monthFont else Fonts.get(ctx, tf, 400)
}
