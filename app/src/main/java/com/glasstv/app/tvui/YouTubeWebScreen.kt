package com.glasstv.app.tvui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.glasstv.app.data.TvState
import org.json.JSONObject

private const val YOUTUBE_HOME_URL = "https://m.youtube.com"

/**
 * Spatial focus-box navigation script injected into YouTube.
 * Allows moving a bright glowing focus box from video to video using the phone remote,
 * clicking the focused item, toggling <video> playback, and searching directly.
 */
private val FOCUS_HELPER_JS = """
(function() {
  if (window.__glassTvInstalled) return;
  window.__glassTvInstalled = true;

  var style = document.createElement('style');
  style.textContent =
    '.gtv-focus { outline: 3px solid #7DD3FC !important; outline-offset: 2px !important; ' +
    'box-shadow: 0 0 18px rgba(125,211,252,0.85) !important; border-radius: 10px !important; ' +
    'position: relative !important; z-index: 9999 !important; transition: transform 0.12s ease !important; }';
  document.head.appendChild(style);

  var currentEl = null;

  function getCandidates() {
    var selectors = [
      'ytm-rich-item-renderer a.media-item-thumbnail-container',
      'ytm-video-with-context-renderer a.media-item-thumbnail-container',
      'ytm-compact-video-renderer a.compact-media-item-image',
      'a[href*="/watch?v="]',
      'a[href*="/shorts/"]',
      'ytm-pivot-bar-item-renderer',
      'button',
      'a[href]'
    ];
    var list = [];
    var seen = new Set();
    for (var s = 0; s < selectors.length; s++) {
      var nodes = document.querySelectorAll(selectors[s]);
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (seen.has(el)) continue;
        var rect = el.getBoundingClientRect();
        if (rect.width >= 36 && rect.height >= 24 && rect.bottom > 0 && rect.right > 0) {
          seen.add(el);
          list.push({ el: el, rect: rect });
        }
      }
      if (s <= 3 && list.length >= 4) break;
    }
    return list;
  }

  function applyFocus(el) {
    if (currentEl) {
      currentEl.classList.remove('gtv-focus');
    }
    currentEl = el;
    if (currentEl) {
      currentEl.classList.add('gtv-focus');
      currentEl.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
    }
  }

  function ensureFocus() {
    if (currentEl && document.body.contains(currentEl)) {
      var r = currentEl.getBoundingClientRect();
      if (r.width > 0 && r.height > 0) return true;
    }
    var cands = getCandidates();
    if (cands.length > 0) {
      applyFocus(cands[0].el);
      return true;
    }
    return false;
  }

  window.__glassTv = {
    focusFirst: function() {
      var cands = getCandidates();
      if (cands.length > 0) applyFocus(cands[0].el);
    },
    move: function(dir) {
      if (!ensureFocus()) return 'none';
      var cands = getCandidates();
      if (cands.length === 0) return 'none';
      var curRect = currentEl.getBoundingClientRect();
      var cx = curRect.left + curRect.width / 2;
      var cy = curRect.top + curRect.height / 2;

      var best = null;
      var bestScore = Infinity;

      for (var i = 0; i < cands.length; i++) {
        var c = cands[i];
        if (c.el === currentEl) continue;
        var r = c.rect;
        var x = r.left + r.width / 2;
        var y = r.top + r.height / 2;
        var dx = x - cx;
        var dy = y - cy;

        var ok = false;
        var score = Infinity;
        if (dir === 'right' && dx > 12) { ok = true; score = dx + Math.abs(dy) * 2.2; }
        else if (dir === 'left' && dx < -12) { ok = true; score = -dx + Math.abs(dy) * 2.2; }
        else if (dir === 'down' && dy > 12) { ok = true; score = dy + Math.abs(dx) * 1.4; }
        else if (dir === 'up' && dy < -12) { ok = true; score = -dy + Math.abs(dx) * 1.4; }

        if (ok && score < bestScore) {
          bestScore = score;
          best = c.el;
        }
      }

      if (best) {
        applyFocus(best);
        return 'moved';
      }
      // If nothing found below/above, scroll page slightly so new videos appear
      if (dir === 'down') window.scrollBy(0, 300);
      if (dir === 'up') window.scrollBy(0, -300);
      return 'scrolled';
    },
    click: function() {
      if (!ensureFocus()) return 'none';
      currentEl.click();
      return 'clicked';
    },
    togglePlay: function() {
      var v = document.querySelector('video');
      if (!v) return 'no-video';
      if (v.paused) { v.play(); return 'playing'; }
      v.pause();
      return 'paused';
    }
  };

  setTimeout(function() { window.__glassTv.focusFirst(); }, 600);
})();
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeWebScreen(
    state: TvState,
    clockText: String,
    modeLabel: String,
    onExitToHome: () -> Unit,
) {
    var pageTitle by remember { mutableStateOf("YouTube") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Execute remote commands sent from TvStateHolder
    LaunchedEffect(state.webCommandSeq) {
        val cmd = state.pendingWebCommand ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        when {
            cmd == "up" || cmd == "down" || cmd == "left" || cmd == "right" -> {
                wv.evaluateJavascript("if(window.__glassTv){window.__glassTv.move('$cmd');}", null)
            }
            cmd == "select" -> {
                wv.evaluateJavascript("if(window.__glassTv){window.__glassTv.click();}", null)
            }
            cmd == "playpause" -> {
                wv.evaluateJavascript("if(window.__glassTv){window.__glassTv.togglePlay();}", null)
            }
            cmd == "back" -> {
                if (wv.canGoBack()) {
                    wv.goBack()
                } else {
                    onExitToHome()
                }
            }
            cmd.startsWith("search:") -> {
                val query = cmd.removePrefix("search:").trim()
                if (query.isNotEmpty()) {
                    val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                    wv.loadUrl("https://m.youtube.com/results?search_query=$encoded")
                }
            }
            cmd == "home" -> {
                wv.loadUrl(YOUTUBE_HOME_URL)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060A13)),
    ) {
        // Slim top status bar showing controls hint & active search
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(Color(0xFF0B1220))
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "YouTube · $pageTitle",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Swipe moves box · OK opens · Keyboard searches · Back returns · $modeLabel · $clockText",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = Color(0xFF7DD3FC),
            )
        }

        // Embedded YouTube WebView
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript(FOCUS_HELPER_JS, null)
                                view?.postDelayed({
                                    view.evaluateJavascript("if(window.__glassTv){window.__glassTv.focusFirst();}", null)
                                }, 900L)
                            }
                        }
                        loadUrl(YOUTUBE_HOME_URL)
                        webViewRef = this
                    }
                },
            )
        }
    }
}
