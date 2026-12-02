package com.fogtone.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.net.URLEncoder

/**
 * Full-page Asda shop in black and gold. Asda's own site runs inside, signed in with
 * your account (the sign-in is kept on the phone, in this page's own cookie store),
 * so Add to trolley works right here. The page is re-skinned dark with gold buttons.
 */
class AsdaActivity : Activity() {
    private lateinit var shop: AsdaShop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0 // white status-bar icons on black
        shop = AsdaShop(this, onClose = { finish() })
        shop.view.fitsSystemWindows = true
        setContentView(shop.view)
        handle(intent, savedInstanceState)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handle(i, null) }

    private fun handle(i: Intent, saved: Bundle?) {
        val url = i.getStringExtra("url")
        when {
            url != null -> shop.load(url)
            saved != null -> shop.restore(saved)
            else -> shop.onShown()
        }
        if (i.getBooleanExtra("focus", false)) shop.focusSearch()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); shop.save(out) }
    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!shop.handleBack()) @Suppress("DEPRECATION") super.onBackPressed() }

    companion object {
        const val HOME = "https://www.asda.com/groceries"
        const val OFFERS = "https://www.asda.com/groceries/special-offers/all-offers"
        const val FAVOURITES = "https://www.asda.com/groceries/favourites"
        const val TROLLEY = "https://www.asda.com/groceries/trolley"
        fun search(q: String) = "https://www.asda.com/groceries/search/" + URLEncoder.encode(q, "UTF-8").replace("+", "%20")

        fun start(ctx: Context, url: String? = null, focusSearch: Boolean = false) {
            ctx.startActivity(
                Intent(ctx, AsdaActivity::class.java)
                    .putExtra("url", url).putExtra("focus", focusSearch)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }

        private val _GOLD = 0xFFE9C46A.toInt()
        private val _GOLD_HI = 0xFFF6DC93.toInt()
        private val _INK = 0xFFF4EAD2.toInt()
        private val _MUTED = 0x99F4EAD2.toInt()

        /** Dark re-skin: flip the page, flip pictures back, paint Asda's buttons gold. */
        const val SKIN_JS = """
(function(){
  if (window.__fogtone) { window.__fogtoneGild && window.__fogtoneGild(); return; }
  window.__fogtone = 1;
  var css = `
    html{filter:invert(1) hue-rotate(180deg)!important;background:#fff!important}
    img,picture,video,canvas,svg image,[style*="background-image"],iframe{filter:invert(1) hue-rotate(180deg)!important}
    .fg-gold{filter:invert(1) hue-rotate(180deg)!important;background:linear-gradient(135deg,#F6DC93,#E9C46A 55%,#C99A3F)!important;
      color:#14110A!important;border:0!important;border-radius:999px!important;font-weight:700!important;box-shadow:0 2px 10px rgba(233,196,106,.35)!important}
    .fg-gold *{color:#14110A!important;fill:#14110A!important;stroke:#14110A!important}
    .fg-gold.fg-sq{border-radius:0 12px 12px 0!important;box-shadow:none!important}
    .fg-ghost{filter:invert(1) hue-rotate(180deg)!important;background:#16140F!important;color:#F3D58B!important;
      border:1px solid rgba(243,213,139,.55)!important;border-radius:999px!important}
    .fg-ghost *{color:#F3D58B!important;fill:#F3D58B!important}
    .fg-orig{filter:invert(1) hue-rotate(180deg)!important;background:#fff!important;border-radius:14px!important}
    .fg-orig img,.fg-orig picture,.fg-orig video,.fg-orig canvas,.fg-orig [style*="background-image"],.fg-orig .fg-gold,.fg-orig .fg-ghost{filter:none!important}
    .fg-orig .fg-orig{filter:none!important}
    img.fg-logo,svg.fg-logo,.fg-logo{display:none!important}
    .fg-logotext{filter:invert(1) hue-rotate(180deg)!important;color:#E9C46A!important;font:900 30px/1 Arial,Helvetica,sans-serif!important;
      letter-spacing:-1px;display:inline-block;vertical-align:middle;text-shadow:0 1px 0 rgba(0,0,0,.4)}
    a,button,[role=button]{-webkit-tap-highlight-color:rgba(233,196,106,.25)}
  `;
  var s=document.createElement('style'); s.id='fogtone-skin'; s.textContent=css;
  (document.head||document.documentElement).appendChild(s);
  var gold=/^(\s*(\+|add|add to trolley|add to basket|checkout|check ?out|continue|sign in|book a slot|book slot|save|search)\b)/i;
  var ghost=/^(\s*(−|-|remove|view trolley|view all|see all|shop now|load more|show more))/i;
  function gild(){
    document.querySelectorAll('button,[role=button],a[class*=button],a[class*=btn],input[type=submit]').forEach(function(b){
      if (b.classList.contains('fg-gold')||b.classList.contains('fg-ghost')) return;
      var t=(b.innerText||b.value||b.getAttribute('aria-label')||'').trim();
      if (!t) return;
      if (gold.test(t)) b.classList.add('fg-gold');
      else if (ghost.test(t)) b.classList.add('fg-ghost');
    });
    // The search button next to Asda's search box (icon only, no words): gold.
    document.querySelectorAll('form').forEach(function(f){
      if(!f.querySelector('input[type=search],input[name*=search i],input[placeholder*=search i],input[aria-label*=search i]')) return;
      f.querySelectorAll('button,[type=submit],[role=button]').forEach(function(b){ if(!b.classList.contains('fg-gold')) b.classList.add('fg-gold','fg-sq'); });
    });
    // The ASDA logo in the header: gold.
    document.querySelectorAll('header a img,header a svg,a[href="/"] img,a[href="/"] svg,a[href$="asda.com/"] svg,a[href$="asda.com/"] img,[class*=logo i] svg,[class*=logo i] img,img[alt*=asda i],svg[aria-label*=asda i]').forEach(function(l){
      var r=l.getBoundingClientRect(); if(r.top>260||r.width<30||r.width>260) return;
      var lab=((l.getAttribute('alt')||'')+(l.getAttribute('aria-label')||'')+(l.closest('a')?(l.closest('a').getAttribute('aria-label')||l.closest('a').getAttribute('href')||''):'')+(l.parentElement&&l.parentElement.className||'')).toString().toLowerCase();
      if(!/asda|logo|home|^\/$/.test(lab) && !(l.closest('a')&&l.closest('a').getAttribute('href')=='/')) return;
      if(l.closest('form')) return;
      // The logo picture can't be recoloured cleanly, so it's swapped for ASDA in gold lettering.
      l.classList.add('fg-logo');
      var prev=l.previousElementSibling;
      if(!(prev&&prev.classList&&prev.classList.contains('fg-logotext'))){
        var t=document.createElement('span'); t.className='fg-logotext'; t.textContent='ASDA';
        l.parentNode.insertBefore(t,l);
      }
    });
  }
  // Products keep Asda's original white look: find each product picture's tile and un-flip it.
  function isProductImg(im){
    var w=im.clientWidth,h=im.clientHeight; if(w<56||h<56) return false;
    var r=w/h; if(r<0.55||r>1.8) return false;
    var src=(im.currentSrc||im.src||'').toLowerCase();
    return !/logo|icon|sprite|banner|badge|flag/.test(src);
  }
  function whiten(){
    var vw=innerWidth,vh=innerHeight;
    // React may redraw a tile and drop our class: put it back.
    [].forEach.call(document.querySelectorAll('img'),function(im){ var t=im.__fgTile; if(t&&t.isConnected&&!t.classList.contains('fg-orig')) t.classList.add('fg-orig'); });
    var imgs=[].slice.call(document.querySelectorAll('img')).filter(function(im){return !im.__fgw && !im.closest('.fg-orig') && isProductImg(im);});
    imgs.forEach(function(im){
      var tile=im.parentElement, el=tile;
      while(el && el.parentElement && el.parentElement!==document.body){
        var up=el.parentElement;
        if(up.offsetWidth>vw*0.72 || up.offsetHeight>vh*0.85 || up.querySelector('h1')) break;
        var n=[].filter.call(up.querySelectorAll('img'),isProductImg).length;
        if(n>1) break;
        el=up;
      }
      tile=el||tile;
      if(tile && tile!==document.body){ tile.classList.add('fg-orig'); im.__fgTile=tile; }
      im.__fgw=1;
    });
  }
  var gild0=gild; gild=function(){ gild0(); try{whiten();}catch(e){} };
  window.__fogtoneGild=gild; gild();
  document.addEventListener('load',function(e){ if(e.target&&e.target.tagName=='IMG'){ clearTimeout(window.__fgL); window.__fgL=setTimeout(gild,150);} },true);
  // Tell Fogtone whether a touch is on something that scrolls sideways (photo carousels etc.).
  function sideways(el){
    for(;el&&el!==document.documentElement;el=el.parentElement){
      var cs=getComputedStyle(el);
      if((cs.overflowX=='auto'||cs.overflowX=='scroll')&&el.scrollWidth>el.clientWidth+4) return 1;
      if(cs.scrollSnapType&&cs.scrollSnapType!='none'&&el.scrollWidth>el.clientWidth+4) return 1;
      if(el.getAttribute&&el.getAttribute('aria-roledescription')=='carousel') return 1;
      var c=el.className; c=(c&&c.baseVal!==undefined)?c.baseVal:(c||'');
      if(/carousel|swiper|slider|slick|glide|splide|gallery|scroller|flicking/i.test(c)) return 1;
    }
    return 0;
  }
  document.addEventListener('touchstart',function(e){
    try{ window.FogtoneShop && FogtoneShop.sideways(sideways(e.target)==1); }catch(x){}
  },{capture:true,passive:true});
  new MutationObserver(function(){ clearTimeout(window.__fgT); window.__fgT=setTimeout(gild,120); })
    .observe(document.documentElement,{childList:true,subtree:true});
})();
"""

        /** Follow the site's own link (trolley, account) if it has one, else go to [fallback]. */
        fun followJs(pattern: String, fallback: String) = """
(function(){
  var re=new RegExp('$pattern','i');
  var els=[].slice.call(document.querySelectorAll('a[href]'));
  for (var i=0;i<els.length;i++){ var a=els[i]; var t=(a.getAttribute('aria-label')||a.innerText||'')+' '+a.getAttribute('href');
    if (re.test(t)) { location.href=a.href; return 1; } }
  location.href='$fallback'; return 0;
})();
"""
    }
}

/** The Asda shop page itself: used full-screen by [AsdaActivity] and as the page after My apps. */
class AsdaShop(private val act: Activity, private val onClose: (() -> Unit)? = null) {
    private val GOLD = 0xFFE9C46A.toInt()
    private val GOLD_HI = 0xFFF6DC93.toInt()
    private val INK = 0xFFF4EAD2.toInt()
    private val MUTED = 0x99F4EAD2.toInt()
    private val HOME = AsdaActivity.HOME
    private val OFFERS = AsdaActivity.OFFERS
    private val FAVOURITES = AsdaActivity.FAVOURITES
    private val TROLLEY = AsdaActivity.TROLLEY
    private val CHECKOUT = "https://www.nxrewards.com/"

    val view: LinearLayout
    lateinit var web: WebView
        private set
    private lateinit var input: EditText
    private lateinit var bar: ProgressBar
    private val tabs = mutableListOf<Pair<TextView, String>>()

    private val ctx: Context get() = act
    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()
    private var loaded = false
    /** What the page said about the current touch: 1 = on a sideways scroller, 0 = not, -1 = not heard yet. */
    @Volatile private var sidewaysTouch = -1
    /** Header and bottom bar take the system bar space when used as a launcher page. */
    private var topPad: View
    private var bottomPad: View

    init {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF070707.toInt())
            isClickable = true
        }
        view = root
        topPad = View(act); root.addView(topPad, LinearLayout.LayoutParams(-1, 0))

        // ── Header: ‹  AsdaShop            ✦ Offers
        val head = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(16), dp(4))
        }
        head.addView(TextView(act).apply {
            text = "‹"; textSize = 30f; setTextColor(INK); setPadding(dp(4), 0, dp(12), dp(4))
            setOnClickListener { onClose?.invoke() ?: load(HOME) }
            if (onClose == null) text = ""
        })
        head.addView(TextView(act).apply {
            val t = SpannableString("AsdaShop")
            t.setSpan(ForegroundColorSpan(GOLD), 4, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = t; textSize = 25f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setTextColor(INK)
            letterSpacing = -0.01f
            setOnClickListener { load(HOME) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(icon(R.drawable.sym_spark, GOLD, 18))
        head.addView(TextView(act).apply {
            text = "Offers"; textSize = 14f; setTextColor(GOLD); setPadding(dp(6), 0, 0, 0)
            setOnClickListener { load(OFFERS) }
        })
        head.addView(TextView(act).apply {
            text = "Checkout"; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF14110A.toInt()); gravity = Gravity.CENTER
            background = goldFill(dp(18).toFloat())
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { load(CHECKOUT) }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) })
        root.addView(head)

        // ── Search pill with gold button
        val searchRow = FrameLayout(act).apply { setPadding(dp(16), dp(10), dp(16), dp(6)) }
        val pill = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0xFF1C1A16.toInt()); cornerRadius = dp(26).toFloat(); setStroke(dp(1), 0x22F3D58B) }
            setPadding(dp(18), dp(4), dp(4), dp(4))
        }
        input = EditText(act).apply {
            hint = "Search Asda"; setHintTextColor(0x80F4EAD2.toInt()); setTextColor(INK); textSize = 16f
            background = null; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, a, e ->
                if (a == EditorInfo.IME_ACTION_SEARCH || e?.keyCode == KeyEvent.KEYCODE_ENTER) { doSearch(); true } else false
            }
        }
        pill.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        pill.addView(FrameLayout(act).apply {
            background = goldFill(dp(18).toFloat())
            addView(icon(R.drawable.ic_s_search, 0xFF14110A.toInt(), 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            setOnClickListener { doSearch() }
        }, LinearLayout.LayoutParams(dp(56), dp(46)))
        searchRow.addView(pill) // not shown: the page uses Asda's own search bar

        // ── "✦ Signed in shopping" hint + quick chips
        root.addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(16), dp(8))
            visibility = View.GONE
            addView(icon(R.drawable.sym_spark, GOLD, 14))
            addView(TextView(context).apply {
                text = "Add to trolley right here, signed in to your Asda account"
                textSize = 12.5f; setTextColor(MUTED); setPadding(dp(8), 0, 0, 0)
            })
        })
        val chips = LinearLayout(act).apply { setPadding(dp(16), 0, dp(10), dp(10)) }
        chips.addView(chip("Offers", R.drawable.ic_s_tag, OFFERS, filled = true))
        chips.addView(chip("Favourites", R.drawable.sym_heart, FAVOURITES))
        chips.addView(chip("Groceries", R.drawable.sym_bag, HOME))
        HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(chips) } // chips hidden for more shop

        // ── Thin gold loading line + the shop itself
        bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressDrawable.setColorFilter(GOLD, PorterDuff.Mode.SRC_IN)
            indeterminateDrawable?.setColorFilter(GOLD, PorterDuff.Mode.SRC_IN)
        }
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(2)))

        val frame = FrameLayout(act).apply {
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f) }
            clipToOutline = true
        }
        web = WebView(act).apply { setBackgroundColor(Color.BLACK) }
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        // ── Bottom bar: Home · (Trolley) · Account
        root.addView(bottomBar())
        bottomPad = View(act).apply { setBackgroundColor(0xFF0B0B0B.toInt()) }
        root.addView(bottomPad, LinearLayout.LayoutParams(-1, 0))

        setupWeb()
    }

    fun setInsets(top: Int, bottom: Int) {
        topPad.layoutParams = topPad.layoutParams.apply { height = top }
        bottomPad.layoutParams = bottomPad.layoutParams.apply { height = bottom }
        view.requestLayout()
    }

    /** First time the page is seen, open Asda (kept lazy so the launcher starts fast). */
    fun onShown() { if (!loaded) load(HOME) }
    fun save(out: Bundle) { web.saveState(out) }
    fun restore(b: Bundle) { web.restoreState(b); loaded = true }
    fun handleBack(): Boolean { if (web.canGoBack()) { web.goBack(); return true }; return false }
    /** Put the cursor in Asda's own search box (retries while the page is still loading). */
    fun focusSearch(tries: Int = 12) {
        web.evaluateJavascript("""(function(){var i=document.querySelector('input[type=search],input[name*=search i],input[placeholder*=search i],input[aria-label*=search i]');
            if(!i) return 0; i.scrollIntoView({block:'center'}); i.focus(); i.click(); return 1;})()""") { r ->
            if (r == "1") {
                web.requestFocus()
                (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(web, 0)
            } else if (tries > 0) web.postDelayed({ focusSearch(tries - 1) }, 500)
        }
    }
    fun hideKeyboard() {
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }

    /**
     * Should this sideways swipe stay with the shop? Only when it's on something that
     * scrolls sideways (photo carousels, offer rails). Anywhere else, it swipes pages.
     */
    fun ownsTouch(rawX: Float, rawY: Float, dx: Float): Boolean {
        if (rawX < dp(28)) return false // left-edge swipe always goes back to My apps
        val r = android.graphics.Rect()
        if (!web.getGlobalVisibleRect(r) || !r.contains(rawX.toInt(), rawY.toInt())) return false
        if (web.canScrollHorizontally(if (dx > 0) -1 else 1)) return true // zoomed-in page
        return sidewaysTouch != 0 // carousels win; if the page hasn't answered yet, play safe
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // Look like ordinary mobile Chrome so Asda's sign-in treats it normally.
            userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
        }
        web.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface fun sideways(on: Boolean) { sidewaysTouch = if (on) 1 else 0 }
        }, "FogtoneShop")
        web.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) sidewaysTouch = -1
            false
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                bar.progress = p
                bar.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE
                if (p > 40) view.evaluateJavascript(AsdaActivity.SKIN_JS, null)
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val host = u.host ?: ""
                // Web pages (Asda, NX Rewards, payment and sign-in steps) all stay in here;
                // only app links (tel:, intent:, mailto: …) go outside.
                if (u.scheme == "http" || u.scheme == "https") return false
                try { act.startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                view.evaluateJavascript(AsdaActivity.SKIN_JS, null); markTab(url)
            }
            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(AsdaActivity.SKIN_JS, null); markTab(url)
                CookieManager.getInstance().flush()
            }
        }
    }

    fun load(url: String) { loaded = true; web.loadUrl(url); markTab(url) }

    private fun doSearch() {
        val q = input.text.toString().trim()
        if (q.isEmpty()) return
        hideKeyboard()
        load(AsdaActivity.search(q))
    }

    private fun openTrolley() = web.evaluateJavascript(AsdaActivity.followJs("trolley|basket|/cart", TROLLEY), null)
    private fun openAccount() = web.evaluateJavascript(AsdaActivity.followJs("my account|sign in|log in|/account|/login", "https://www.asda.com/account"), null)

    // ── little builders ───────────────────────────────────────────────

    private fun goldFill(r: Float) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(GOLD_HI, GOLD, 0xFFC99A3F.toInt())).apply { cornerRadius = r }

    private fun icon(res: Int, tint: Int, size: Int) = ImageView(act).apply {
        setImageResource(res); setColorFilter(tint)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun chip(label: String, res: Int, url: String, filled: Boolean = false): View {
        val c = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(18), dp(10))
            background = if (filled) goldFill(dp(22).toFloat())
            else GradientDrawable().apply { setColor(0xFF121110.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0x40F3D58B) }
            setOnClickListener { load(url) }
        }
        val fg = if (filled) 0xFF14110A.toInt() else INK
        c.addView(icon(res, if (filled) fg else GOLD, 18))
        val t = TextView(act).apply {
            text = label; textSize = 14f; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), 0, 0, 0)
        }
        c.addView(t)
        if (!filled) tabs += t to url
        return c.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) } }
    }

    private fun markTab(url: String) {
        for ((t, u) in tabs) t.setTextColor(if (url.startsWith(u) && u != HOME) GOLD else INK)
    }

    private fun bottomBar(): View {
        val wrap = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
        val strip = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF0B0B0B.toInt())
            setPadding(0, dp(10), 0, dp(8))
        }
        fun navItem(label: String, res: Int, color: Int, onTap: () -> Unit) = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(icon(res, color, 26).apply { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL })
            addView(TextView(context).apply { text = label; textSize = 12f; setTextColor(color); gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
            val tv = TypedValue(); context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            if (tv.resourceId != 0) foreground = context.getDrawable(tv.resourceId)
            setOnClickListener { onTap() }
        }
        strip.addView(navItem("Home", R.drawable.sym_home, GOLD) { load(HOME) }, LinearLayout.LayoutParams(0, -2, 1f))
        strip.addView(TextView(act).apply {
            text = "Trolley"; textSize = 12f; setTextColor(GOLD); gravity = Gravity.CENTER or Gravity.BOTTOM
            setPadding(0, dp(30), 0, 0)
            setOnClickListener { openTrolley() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        strip.addView(navItem("Account", R.drawable.sym_user, 0xFFBDB6A6.toInt()) { openAccount() }, LinearLayout.LayoutParams(0, -2, 1f))

        // Thin gold rule along the top of the bar
        val rule = View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x00E9C46A, 0x66E9C46A, 0x00E9C46A))
        }
        wrap.addView(strip, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { topMargin = dp(22) })
        wrap.addView(rule, FrameLayout.LayoutParams(-1, dp(1), Gravity.TOP).apply { topMargin = dp(22) })

        // Raised gold ring in the middle (the trolley), like a Scan button
        val ring = FrameLayout(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF0B0B0B.toInt()); setStroke(dp(3), GOLD) }
            elevation = dp(6).toFloat()
            addView(icon(R.drawable.sym_cart, GOLD, 30), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
            setOnClickListener { openTrolley() }
        }
        wrap.addView(ring, FrameLayout.LayoutParams(dp(66), dp(66), Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        return wrap.apply { layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT) }
    }
}
