package com.forge.ai.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

@Serializable
data class DomNode(
    val id: Int,
    val role: String,
    val label: String,
    val href: String = "",
    val inputType: String = "",
    val rect: String = ""
)

@Serializable
data class DomSnapshot(
    val title: String,
    val url: String,
    val text: String,
    val nodes: List<DomNode> = emptyList()
)

object DomBridgeScripts {

    private val json = Json { ignoreUnknownKeys = true }

    val SNAPSHOT_SCRIPT: String = """
        (function() {
          let nextId = 1;
          document.querySelectorAll('[data-forge-id]').forEach(el=>el.removeAttribute('data-forge-id'));
          const nodes = [];
          const seen = new Set();

          function isVisible(el) {
            if (!el || el.nodeType !== 1) return false;
            const style = window.getComputedStyle(el);
            if (!style || style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity) === 0) return false;
            const r = el.getBoundingClientRect();
            return r.width > 1 && r.height > 1 && r.bottom >= 0 && r.top <= (window.innerHeight + 400);
          }

          function collect(root) {
            if (!root) return;
            const candidates = root.querySelectorAll('a,button,input,textarea,select,[role="button"],[role="link"],[role="menuitem"],[onclick]');
            for (const el of candidates) {
              if (nodes.length>=60) return;
              if (el.disabled || el.getAttribute("aria-disabled")==="true" || el.closest('[inert],[aria-hidden="true"]')) continue;
              if (seen.has(el) || !isVisible(el)) continue;
              seen.add(el);
              const id = nextId++;
              el.setAttribute('data-forge-id', String(id));
              const r = el.getBoundingClientRect();
              const role = el.getAttribute('role') || el.tagName.toLowerCase();
              const label = (
                el.getAttribute('aria-label') ||
                (el.getAttribute('aria-labelledby')||'').split(' ').map(k=>el.ownerDocument.getElementById(k)?.innerText||'').join(' ').trim() ||
                el.labels?.[0]?.innerText ||
                el.innerText ||
                el.getAttribute('placeholder') ||
                el.getAttribute('title') ||
                el.getAttribute('alt') ||
                ''
              ).replace(/\s+/g, ' ').trim().slice(0, 80);
              const href = el.getAttribute('href') || '';
              const inputType = el.getAttribute('type') || '';
              nodes.push({
                id: id,
                role: role,
                label: label,
                href: href,
                inputType: inputType,
                rect: Math.round(r.left) + ',' + Math.round(r.top) + ',' + Math.round(r.width) + 'x' + Math.round(r.height)
              });
              if (nodes.length >= 60) break;
            }
            const all = root.querySelectorAll('*');
            for (const el of all) {
              if (el.shadowRoot) collect(el.shadowRoot);
            }
            const frames = root.querySelectorAll('iframe');
            for (const fr of frames) {
              try {
                if (fr.contentDocument) collect(fr.contentDocument);
              } catch (e) {}
            }
          }

          collect(document);
          const bodyText = (document.body ? document.body.innerText : '')
            .replace(/\s+/g, ' ')
            .trim()
            .slice(0, 4500);

          return JSON.stringify({
            title: document.title || '',
            url: window.location.href || '',
            text: bodyText,
            nodes: nodes
          });
        })();
    """.trimIndent()

    fun clickScript(nodeId: Int): String = """
        (function() {
          function findById(root) {
            if (!root) return null;
            const direct = root.querySelector('[data-forge-id="$nodeId"]');
            if (direct) return direct;
            for (const el of root.querySelectorAll('*')) {
              if (el.shadowRoot) {
                const found = findById(el.shadowRoot);
                if (found) return found;
              }
            }
            for (const fr of root.querySelectorAll('iframe')) {
              try {
                const found = findById(fr.contentDocument);
                if (found) return found;
              } catch (e) {}
            }
            return null;
          }
          const el = findById(document);
          if (!el || !el.isConnected || el.matches(':disabled,[aria-disabled=true]') || !el.getClientRects().length) return JSON.stringify({ ok: false, error: 'Node $nodeId not found' });
          const label = (el.innerText || el.getAttribute('aria-label') || el.value || '').trim();
          const type = (el.getAttribute('type') || '').toLowerCase();
          el.scrollIntoView({ behavior: 'instant', block: 'center' });
          el.focus();
          el.click();
          return JSON.stringify({ ok: true, label: label, type: type, tag: el.tagName.toLowerCase() });
        })();
    """.trimIndent()

    fun typeScript(nodeId: Int, text: String, submit: Boolean): String {
        val literal = kotlinx.serialization.json.JsonPrimitive(text).toString()
        return """
            (function() {
              const el = document.querySelector('[data-forge-id="$nodeId"]');
              if (!el || el.disabled || el.readOnly || $submit || !['text','search','textarea','select-one'].includes(el.type))
                return JSON.stringify({ok:false,error:'Unsupported field or submission'});
              const value = $literal;
              const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el),'value')?.set;
              if (!setter) return JSON.stringify({ok:false,error:'No value setter'});
              setter.call(el,value);
              el.dispatchEvent(new Event('input',{bubbles:true}));
              el.dispatchEvent(new Event('change',{bubbles:true}));
              return JSON.stringify({ok:el.isConnected && el.value===value,error:'Value did not persist'});
            })();
        """.trimIndent()
    }

    internal fun recover(old:DomNode, fresh:List<DomNode>):DomNode? =
        fresh.singleOrNull { it.role==old.role && it.inputType==old.inputType &&
            it.label==old.label && it.href==old.href && (old.label.isNotBlank() || old.href.isNotBlank()) }

    fun scrollScript(direction: String, amount: Int): String {
        val delta = if (direction.equals("up", ignoreCase = true)) -amount else amount
        return """
            (function() {
              const before = window.scrollY;
              window.scrollBy(0,$delta);
              return JSON.stringify({ ok: window.scrollY!==before, scrollY: window.scrollY, maxScroll: document.documentElement.scrollHeight });
            })();
        """.trimIndent()
    }

    fun extractScript(target: String): String = """
        (function() {
          const target = ${kotlinx.serialization.json.JsonPrimitive(target.lowercase())};
          if (target === 'links') {
            const links = [];
            for (const a of document.querySelectorAll('a[href]')) {
              const txt = (a.innerText || a.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
              if (a.href && a.href.startsWith('http')) {
                links.push({ text: txt.slice(0, 80), href: a.href });
              }
            }
            return JSON.stringify({ links: links.slice(0, 80) });
          }
          if (target === 'tables') {
            const tables = [];
            for (const tbl of document.querySelectorAll('table')) {
              const rows = [];
              for (const tr of tbl.querySelectorAll('tr')) {
                const cells = Array.from(tr.querySelectorAll('th,td')).map(c => c.innerText.replace(/\s+/g, ' ').trim());
                if (cells.length) rows.push(cells);
              }
              if (rows.length) tables.push(rows.slice(0, 25));
            }
            return JSON.stringify({ tables: tables.slice(0, 5) });
          }
          if (target === 'json_ld') {
            const ld = [];
            for (const s of document.querySelectorAll('script[type="application/ld+json"]')) {
              try { ld.push(JSON.parse(s.textContent)); } catch (e) {}
            }
            const og = {};
            for (const m of document.querySelectorAll('meta[property^="og:"], meta[name="description"]')) {
              const k = m.getAttribute('property') || m.getAttribute('name');
              const v = m.getAttribute('content');
              if (k && v) og[k] = v;
            }
            return JSON.stringify({ json_ld: ld.slice(0, 5), meta: og });
          }
          const text = (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 6000);
          return JSON.stringify({ text: text });
        })();
    """.trimIndent()

    fun parseDomSnapshot(rawJson: String): DomSnapshot {
        val cleaned = rawJson.trim().let { raw ->
            if (raw.startsWith("\"") && raw.endsWith("\"")) {
                json.decodeFromString<String>(raw)
            } else raw
        }
        val obj = json.parseToJsonElement(cleaned).jsonObject
        val nodes = obj["nodes"]?.jsonArray?.mapNotNull { el ->
            val n = el.jsonObject
            val id = n["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            DomNode(
                id = id,
                role = n["role"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                label = n["label"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                href = n["href"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                inputType = n["inputType"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                rect = n["rect"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }.orEmpty()

        return DomSnapshot(
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            nodes = nodes
        )
    }

    fun deduplicateUrls(urls: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        urls.forEach { raw ->
            val canonical = runCatching {
                val uri = URI(raw.trim())
                val scheme = uri.scheme?.lowercase() ?: return@runCatching null
                if (scheme != "http" && scheme != "https") return@runCatching null
                val host = uri.host?.lowercase() ?: return@runCatching null
                val path = (uri.path ?: "").trimEnd('/')
                val query = uri.query?.takeIf { it.isNotBlank() }?.let { "?$it" } ?: ""
                "$scheme://$host$path$query"
            }.getOrNull()
            if (!canonical.isNullOrBlank()) seen.add(canonical)
        }
        return seen.toList()
    }

    fun isIrreversibleLabel(label: String): Boolean {
        val lower = label.lowercase()
        val keywords = listOf(
            "pay", "checkout", "place order", "buy now", "purchase",
            "confirm payment", "delete account", "remove account",
            "sign in", "log in", "login", "send message", "transfer"
        )
        return keywords.any { lower.contains(it) }
    }
}
