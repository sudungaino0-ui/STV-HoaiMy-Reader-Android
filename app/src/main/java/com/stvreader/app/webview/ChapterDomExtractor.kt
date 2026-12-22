package com.stvreader.app.webview

import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

data class ExtractedChapterPayload(
    val title: String,
    val paragraphs: List<String>
)

object ChapterDomExtractor {

    const val BRIDGE_NAME = "STVBridge"

    private const val EXTRACTION_JS = """
        (function() {
          try {
            var removeSelectors = [
              'script', 'style', 'noscript', 'iframe', 'header', 'footer', 'nav', 'aside',
              'form', 'button', '.ads', '.ad-box', '.advertisement', '[id*="ads"]', '[class*="ads"]',
              '#comment', '#comments', '.comment-box', '.comment-section',
              '.tts-bar', '.tts-controls', '.web-tts', '#btn-tts', '#read-aloud',
              '[onclick*="speech"]', '[onclick*="tts"]', '.chapter-nav', '.toolbar', '.share-box'
            ];

            var container =
              document.querySelector('#content-container .contentbox') ||
              document.querySelector('#content-container') ||
              document.querySelector('.contentbox') ||
              document.querySelector('#maincontent') ||
              document.querySelector('#chapter-content') ||
              document.querySelector('article') ||
              document.body;

            if (!container) {
              window.STVBridge.onChapterExtracted(JSON.stringify({ title: document.title, paragraphs: [] }));
              return;
            }

            var clone = container.cloneNode(true);
            removeSelectors.forEach(function(sel) {
              clone.querySelectorAll(sel).forEach(function(el) { el.remove(); });
            });
            clone.querySelectorAll('br').forEach(function(br) {
              br.replaceWith(document.createTextNode('\n'));
            });

            var rawText = (clone.innerText || clone.textContent || '');
            var paragraphs = rawText
              .split(/\n+/)
              .map(function(line) { return line.replace(/\s+/g, ' ').trim(); })
              .filter(function(line) {
                return line.length >= 2 &&
                  !/^\s*nguồn:\s*sangtacviet/i.test(line) &&
                  !/^\s*@\s*bạn đang đọc truyện tại/i.test(line);
              });

            var titleNode = document.querySelector('#bookchapnameholder, .chapter-title, h1');
            var title = titleNode ? titleNode.textContent.trim() : document.title;

            window.STVBridge.onChapterExtracted(JSON.stringify({
              title: title,
              paragraphs: paragraphs
            }));
          } catch (e) {
            window.STVBridge.onExtractionError(String(e));
          }
        })();
    """

    fun extractFromWebView(webView: WebView) {
        webView.evaluateJavascript(EXTRACTION_JS, null)
    }

    class StvJsBridge(
        private val onExtracted: (ExtractedChapterPayload) -> Unit,
        private val onError: (String) -> Unit
    ) {
        @JavascriptInterface
        fun onChapterExtracted(jsonPayload: String) {
            try {
                val obj = JSONObject(jsonPayload)
                val title = obj.optString("title", "Chương truyện")
                val arr = obj.optJSONArray("paragraphs")
                val list = mutableListOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val text = arr.optString(i).trim()
                        if (text.isNotEmpty()) list.add(text)
                    }
                }
                onExtracted(ExtractedChapterPayload(title, list))
            } catch (e: Exception) {
                onError(e.message ?: "Lỗi phân tích DOM chương truyện")
            }
        }

        @JavascriptInterface
        fun onExtractionError(message: String) {
            onError(message)
        }
    }
}
