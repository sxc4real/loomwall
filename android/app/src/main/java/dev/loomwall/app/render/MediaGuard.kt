package dev.loomwall.app.render

import java.util.Locale

/**
 * Injected before page scripts execute to:
 * 1) Configure an exact physical-pixel viewport (scaled by renderScalePct) with
 *    effective DPR=1 so canvases that ignore devicePixelRatio render crisp native
 *    2K/FHD without double-multiplying DPR on canvases that already honor it.
 * 2) Keep body/#canvas filling the screen inside Android WebView and cover portrait backgrounds.
 * 3) Track AudioContext / HTMLMediaElement for clean pause/resume audio control.
 */
object MediaGuard {

    fun buildBootstrapScript(targetFps: Int, audioEnabled: Boolean): String {
        val allowAudio = if (audioEnabled) "true" else "false"
        return """
<script>
(function(){
  if (window.__loomwallGuardInstalled) return;
  window.__loomwallGuardInstalled = true;
  try {
    Object.defineProperty(window, 'devicePixelRatio', { get: function(){ return 1; }, configurable: true });
  } catch (e) {}

  // Debounce synchronous localStorage.setItem writes during live slider dragging so
  // wallpaper scripts (e.g. layoutControl.save()) never stall Chromium's main thread.
  try {
    var _ls = window.localStorage;
    if (_ls && typeof Storage !== 'undefined' && Storage.prototype) {
      var _origProtoSet = Storage.prototype.setItem;
      var _origProtoGet = Storage.prototype.getItem;
      var _origProtoRemove = Storage.prototype.removeItem;
      var _origProtoClear = Storage.prototype.clear;
      var _mem = Object.create(null);
      var _dirty = Object.create(null);
      var _flushTimer = null;
      var _flush = function() {
        _flushTimer = null;
        var keys = Object.keys(_dirty);
        for (var i = 0; i < keys.length; i++) {
          var k = keys[i];
          delete _dirty[k];
          try { _origProtoSet.call(_ls, k, _mem[k]); } catch (e) {}
        }
      };
      Storage.prototype.setItem = function(key, val) {
        if (this === _ls) {
          var s = String(val);
          if (_mem[key] === s) return;
          _mem[key] = s;
          _dirty[key] = 1;
          if (!_flushTimer) _flushTimer = setTimeout(_flush, 280);
          return;
        }
        return _origProtoSet.call(this, key, val);
      };
      Storage.prototype.getItem = function(key) {
        if (this === _ls && Object.prototype.hasOwnProperty.call(_mem, key)) {
          return _mem[key];
        }
        return _origProtoGet.call(this, key);
      };
      Storage.prototype.removeItem = function(key) {
        if (this === _ls) {
          delete _mem[key];
          delete _dirty[key];
        }
        return _origProtoRemove.call(this, key);
      };
      Storage.prototype.clear = function() {
        if (this === _ls) {
          _mem = Object.create(null);
          _dirty = Object.create(null);
        }
        return _origProtoClear.call(this);
      };
      window.addEventListener('pagehide', _flush);
      document.addEventListener('visibilitychange', function() {
        if (document.visibilityState === 'hidden') _flush();
      });
    }
  } catch (e) {}

  var _paused = false;
  var _allowAudio = $allowAudio;
  var _contexts = [];
  var _pausedMedia = [];

  var OrigAC = window.AudioContext || window.webkitAudioContext;
  if (OrigAC) {
    var WrappedAC = function() {
      var ctx = new (Function.prototype.bind.apply(OrigAC, [null].concat(Array.prototype.slice.call(arguments))))();
      _contexts.push(ctx);
      if (_paused || !_allowAudio) {
        try { ctx.suspend(); } catch (e) {}
      }
      return ctx;
    };
    WrappedAC.prototype = OrigAC.prototype;
    window.AudioContext = WrappedAC;
    if (window.webkitAudioContext) window.webkitAudioContext = WrappedAC;
  }

  var origPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function() {
    if (!_allowAudio) {
      try { this.muted = true; } catch (e) {}
    }
    if (_paused) {
      if (_pausedMedia.indexOf(this) < 0) _pausedMedia.push(this);
      return Promise.resolve();
    }
    return origPlay.apply(this, arguments);
  };

  window.__loomwallTargetFps = ${targetFps.coerceIn(15, 120)};

  window.__loomwallSetPaused = function(paused) {
    _paused = !!paused;
    for (var i = 0; i < _contexts.length; i++) {
      try {
        if (_paused || !_allowAudio) _contexts[i].suspend();
        else _contexts[i].resume();
      } catch (e) {}
    }
    var media = document.querySelectorAll('audio,video');
    for (var j = 0; j < media.length; j++) {
      var el = media[j];
      if (_paused) {
        if (!el.paused) {
          if (_pausedMedia.indexOf(el) < 0) _pausedMedia.push(el);
          try { el.pause(); } catch (e) {}
        }
      } else if (_allowAudio && _pausedMedia.indexOf(el) >= 0) {
        try { origPlay.call(el); } catch (e) {}
      }
    }
    if (!_paused) _pausedMedia = [];
    if (window.wallpaperPropertyListener && typeof window.wallpaperPropertyListener.setPaused === 'function') {
      try { window.wallpaperPropertyListener.setPaused(_paused); } catch (e) {}
    }
  };

  window.__loomwallSetAudioEnabled = function(enabled) {
    _allowAudio = !!enabled;
    var media = document.querySelectorAll('audio,video');
    for (var i = 0; i < media.length; i++) {
      try { media[i].muted = !_allowAudio; } catch (e) {}
    }
    for (var j = 0; j < _contexts.length; j++) {
      try {
        if (!_allowAudio || _paused) _contexts[j].suspend();
        else _contexts[j].resume();
      } catch (e) {}
    }
  };
})();
</script>
""".trimIndent()
    }

    fun injectIntoHtml(
        rawHtml: String,
        scriptBlock: String,
        targetWidthPx: Int = 0,
        targetHeightPx: Int = 0,
        density: Float = 1f,
    ): String {
        val vpMeta = if (targetWidthPx > 0 && targetHeightPx > 0 && density > 0f) {
            val cssW = targetWidthPx
            val scale = (1f / density).coerceIn(0.1f, 12.0f)
            // Keep aspect ratio exact in case initial-scale is clamped
            val sStr = String.format(Locale.US, "%.6f", scale)
            "<meta name=\"viewport\" content=\"width=$cssW, initial-scale=$sStr, minimum-scale=$sStr, maximum-scale=$sStr, user-scalable=no\">\n"
        } else {
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">\n"
        }

        // Strip any existing viewport meta so our exact native-resolution viewport wins cleanly.
        val cleaned = Regex("""<meta\s+[^>]*name\s*=\s*["']?viewport["']?[^>]*>""", RegexOption.IGNORE_CASE)
            .replace(rawHtml, "")

        val layoutFixStyle =
            "<style id=\"__loomwall_layout_fix\">" +
                "html,body{position:fixed!important;inset:0!important;width:100%!important;height:100%!important;margin:0!important;padding:0!important;overflow:hidden!important;overscroll-behavior:none!important;touch-action:none!important;}" +
                "#canvas{position:fixed!important;inset:0!important;width:100%!important;height:100%!important;}" +
                "#bg-layer{position:fixed!important;inset:0!important;width:100%!important;height:100%!important;background-size:cover!important;background-position:center center!important;background-repeat:no-repeat!important;}" +
                "</style>\n"

        val metaCharset = Regex("""<meta\s+[^>]*charset[^>]*>""", RegexOption.IGNORE_CASE).find(cleaned)
        val stage1 = if (metaCharset != null) {
            val end = metaCharset.range.last + 1
            cleaned.substring(0, end) + "\n" + vpMeta + cleaned.substring(end)
        } else {
            val headIdx = cleaned.lowercase().indexOf("<head")
            if (headIdx >= 0) {
                val closeBracket = cleaned.indexOf('>', headIdx)
                if (closeBracket >= 0) {
                    cleaned.substring(0, closeBracket + 1) + "\n" + vpMeta + cleaned.substring(closeBracket + 1)
                } else cleaned
            } else cleaned
        }

        val headCloseIdx = stage1.lowercase().indexOf("</head>")
        if (headCloseIdx >= 0) {
            return stage1.substring(0, headCloseIdx) + "\n" + layoutFixStyle + scriptBlock + "\n" + stage1.substring(headCloseIdx)
        }
        return vpMeta + layoutFixStyle + scriptBlock + "\n" + stage1
    }
}
