package dev.loomwall.app.net

/**
 * Self-contained single-file HTML upload portal served at GET / on port 38470.
 * Allows any desktop browser (or tablet/secondary phone) on the same Wi-Fi to:
 *  - drag-and-drop a Wallpaper Engine web wallpaper FOLDER directly (auto-packed
 *    into a standard UTF-8 STORE-mode ZIP entirely offline in the browser), OR
 *  - drag-and-drop / pick a standard .zip package.
 *
 * Security: never embeds the active pairing code in the HTML response.
 */
object WebUploadPage {
    fun render(deviceName: String, version: String): String {
        val safeName = escapeHtml(deviceName.ifBlank { "Android" })
        val safeVersion = escapeHtml(version.ifBlank { "2.1.7" })
        return """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>织影壁纸 · 网页直传</title>
<style>
  :root {
    --bg: #0c0c0e;
    --card: #16161a;
    --card-border: rgba(255,255,255,.08);
    --surface: #1f1f24;
    --text: #f5f5f7;
    --text-2: #a1a1aa;
    --text-3: #6e6e77;
    --accent: #ffffff;
    --on-accent: #0c0c0e;
    --ok: #34d399;
    --err: #fb7185;
    --drop-bg: rgba(255,255,255,.03);
    --drop-active: rgba(255,255,255,.09);
  }
  @media (prefers-color-scheme: light) {
    :root {
      --bg: #f4f4f6;
      --card: #ffffff;
      --card-border: rgba(0,0,0,.07);
      --surface: #f1f1f4;
      --text: #111113;
      --text-2: #52525b;
      --text-3: #8c8c96;
      --accent: #111113;
      --on-accent: #ffffff;
      --ok: #059669;
      --err: #e11d48;
      --drop-bg: rgba(0,0,0,.02);
      --drop-active: rgba(0,0,0,.06);
    }
  }
  * { box-sizing: border-box; }
  html, body {
    margin: 0;
    padding: 0;
    min-height: 100%;
    background: var(--bg);
    color: var(--text);
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif;
    -webkit-font-smoothing: antialiased;
  }
  body {
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 28px 18px;
  }
  .wrap { width: 100%; max-width: 470px; }
  .header {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    margin-bottom: 18px;
    padding: 0 4px;
  }
  .brand { font-size: 22px; font-weight: 700; letter-spacing: -0.4px; }
  .status {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    font-size: 12.5px;
    color: var(--text-2);
  }
  .dot {
    width: 7px;
    height: 7px;
    border-radius: 999px;
    background: var(--ok);
    box-shadow: 0 0 0 3px color-mix(in srgb, var(--ok) 20%, transparent);
  }
  .card {
    background: var(--card);
    border: 1px solid var(--card-border);
    border-radius: 24px;
    padding: 22px;
    box-shadow: 0 18px 48px rgba(0,0,0,.18);
  }
  .device-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 12px 14px;
    border-radius: 14px;
    background: var(--surface);
    margin-bottom: 18px;
    font-size: 13px;
  }
  .device-label { color: var(--text-3); }
  .device-name { font-weight: 600; color: var(--text); }
  .field { margin-bottom: 14px; }
  label {
    display: block;
    font-size: 12.5px;
    color: var(--text-2);
    margin-bottom: 7px;
    padding-left: 2px;
  }
  input[type="text"] {
    width: 100%;
    height: 46px;
    border-radius: 14px;
    border: 1px solid var(--card-border);
    background: var(--surface);
    color: var(--text);
    padding: 0 14px;
    font-size: 15px;
    outline: none;
    transition: border-color .18s ease;
  }
  input[type="text"]:focus { border-color: var(--accent); }
  #codeInput {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 20px;
    font-weight: 700;
    letter-spacing: 6px;
    text-align: center;
  }
  .drop {
    margin-top: 16px;
    border: 1.5px dashed color-mix(in srgb, var(--text-3) 55%, transparent);
    border-radius: 18px;
    background: var(--drop-bg);
    padding: 24px 16px 20px;
    text-align: center;
    transition: background .16s ease, border-color .16s ease, transform .12s ease;
  }
  .drop.active {
    background: var(--drop-active);
    border-color: var(--accent);
    transform: scale(0.992);
  }
  .drop-title { font-size: 15px; font-weight: 600; color: var(--text); }
  .drop-sub { margin-top: 6px; font-size: 12px; color: var(--text-3); line-height: 1.5; }
  .pick-row {
    display: flex;
    gap: 10px;
    justify-content: center;
    margin-top: 15px;
  }
  .pick-btn {
    height: 36px;
    padding: 0 16px;
    border-radius: 999px;
    border: 1px solid var(--card-border);
    background: var(--surface);
    color: var(--text);
    font-size: 12.5px;
    font-weight: 600;
    cursor: pointer;
    transition: opacity .15s ease, transform .12s ease;
  }
  .pick-btn:hover { opacity: .88; }
  .pick-btn:active { transform: scale(0.97); }
  .pick-btn:disabled { opacity: .45; cursor: not-allowed; }
  .file-chip {
    display: none;
    margin-top: 12px;
    padding: 10px 13px;
    border-radius: 12px;
    background: var(--surface);
    font-size: 13px;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  .file-chip.show { display: flex; }
  .file-name {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    color: var(--text);
    font-weight: 500;
  }
  .file-size {
    color: var(--text-3);
    flex-shrink: 0;
    font-family: ui-monospace, monospace;
    font-size: 12px;
  }
  .progress-wrap { display: none; margin-top: 16px; }
  .progress-wrap.show { display: block; }
  .bar-bg {
    height: 6px;
    border-radius: 999px;
    background: var(--surface);
    overflow: hidden;
  }
  .bar-fill {
    height: 100%;
    width: 0%;
    border-radius: 999px;
    background: var(--accent);
    transition: width .12s linear;
  }
  .progress-text {
    display: flex;
    justify-content: space-between;
    margin-top: 7px;
    font-size: 12px;
    color: var(--text-2);
    font-family: ui-monospace, monospace;
  }
  .btn {
    margin-top: 18px;
    width: 100%;
    height: 48px;
    border: none;
    border-radius: 999px;
    background: var(--accent);
    color: var(--on-accent);
    font-size: 15px;
    font-weight: 600;
    cursor: pointer;
    transition: opacity .16s ease, transform .12s ease;
  }
  .btn:active { transform: scale(0.98); }
  .btn:disabled { opacity: .38; cursor: not-allowed; transform: none; }
  .dup-box {
    display: none;
    margin-top: 12px;
    padding: 12px 13px;
    border-radius: 14px;
    background: color-mix(in srgb, #f59e0b 12%, transparent);
    font-size: 12.5px;
    color: var(--text);
  }
  .dup-box.show { display: block; }
  .dup-row {
    display: flex;
    gap: 14px;
    margin-top: 8px;
  }
  .dup-row label {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    margin: 0;
    padding: 0;
    font-size: 12.5px;
    color: var(--text);
    cursor: pointer;
  }
  .msg {
    display: none;
    margin-top: 14px;
    padding: 11px 14px;
    border-radius: 14px;
    font-size: 13px;
    line-height: 1.45;
  }
  .msg.show { display: block; }
  .msg.ok { background: color-mix(in srgb, var(--ok) 14%, transparent); color: var(--ok); }
  .msg.err { background: color-mix(in srgb, var(--err) 14%, transparent); color: var(--err); }
  .footer {
    text-align: center;
    margin-top: 16px;
    font-size: 12px;
    color: var(--text-3);
  }
  input[type="file"] { display: none; }
</style>
</head>
<body>
<div class="wrap">
  <div class="header">
    <div class="brand">织影壁纸</div>
    <div class="status"><span class="dot"></span>网页直传</div>
  </div>
  <div class="card">
    <div class="device-row">
      <span class="device-label">接收设备</span>
      <span class="device-name">$safeName</span>
    </div>

    <div class="field">
      <label for="codeInput">6 位配对码（见手机「配对」页）</label>
      <input id="codeInput" type="text" inputmode="numeric" maxlength="6" autocomplete="off" placeholder="000000" />
    </div>

    <div class="field">
      <label for="titleInput">壁纸名称（可选）</label>
      <input id="titleInput" type="text" maxlength="64" placeholder="自动读取 project.json 标题或文件夹名" />
    </div>

    <div id="dropZone" class="drop">
      <div class="drop-title">拖拽壁纸文件夹或 ZIP 到这里</div>
      <div class="drop-sub">仅支持 Wallpaper Engine 的 web 网页壁纸（不支持 scene / video）<br/>浏览器离线自动打包 · 最大 250 MB</div>
      <div class="pick-row">
        <button id="pickFolderBtn" class="pick-btn" type="button">选择文件夹</button>
        <button id="pickZipBtn" class="pick-btn" type="button">选择 ZIP</button>
      </div>
      <input id="folderInput" type="file" webkitdirectory directory multiple />
      <input id="zipInput" type="file" accept=".zip,application/zip" />
    </div>

    <div id="fileChip" class="file-chip">
      <span id="fileName" class="file-name"></span>
      <span id="fileSize" class="file-size"></span>
    </div>

    <div id="dupBox" class="dup-box">
      <div id="dupText">壁纸库中已存在同名壁纸，请选择处理方式：</div>
      <div class="dup-row">
        <label><input type="radio" name="dupMode" value="overwrite" checked /> 覆盖更新（保留参数）</label>
        <label><input type="radio" name="dupMode" value="copy" /> 另存为新壁纸</label>
      </div>
    </div>

    <div id="progressWrap" class="progress-wrap">
      <div class="bar-bg"><div id="barFill" class="bar-fill"></div></div>
      <div class="progress-text">
        <span id="progressLabel">准备中…</span>
        <span id="progressPct">0%</span>
      </div>
    </div>

    <button id="uploadBtn" class="btn" disabled>发送到手机</button>
    <div id="msgBox" class="msg"></div>
  </div>
  <div class="footer">LoomWall v$safeVersion · 局域网直传，不经过云端</div>
</div>

<script>
(function () {
  var MAX_FILES = 4000;
  var MAX_BYTES = 250 * 1024 * 1024;

  var codeInput = document.getElementById('codeInput');
  var titleInput = document.getElementById('titleInput');
  var dropZone = document.getElementById('dropZone');
  var pickFolderBtn = document.getElementById('pickFolderBtn');
  var pickZipBtn = document.getElementById('pickZipBtn');
  var folderInput = document.getElementById('folderInput');
  var zipInput = document.getElementById('zipInput');
  var fileChip = document.getElementById('fileChip');
  var fileNameEl = document.getElementById('fileName');
  var fileSizeEl = document.getElementById('fileSize');
  var dupBox = document.getElementById('dupBox');
  var dupText = document.getElementById('dupText');
  var progressWrap = document.getElementById('progressWrap');
  var barFill = document.getElementById('barFill');
  var progressLabel = document.getElementById('progressLabel');
  var progressPct = document.getElementById('progressPct');
  var uploadBtn = document.getElementById('uploadBtn');
  var msgBox = document.getElementById('msgBox');

  // Selection can be either { kind: 'zip', file } or { kind: 'folder', name, entries: [{path, file}], totalBytes }
  var selection = null;
  var busy = false;
  var dupExists = false;

  function checkDuplicateTitle(title) {
    dupExists = false;
    dupBox.classList.remove('show');
    var clean = (title || '').trim();
    if (!clean) return;
    fetch('/api/check-title?title=' + encodeURIComponent(clean))
      .then(function (r) { return r.json(); })
      .then(function (d) {
        if (d && d.ok && d.exists) {
          dupExists = true;
          dupText.textContent = '已存在同名壁纸「' + (d.title || clean) + '」，请选择处理方式：';
          dupBox.classList.add('show');
        }
      })
      .catch(function () {});
  }

  function currentReplaceMode() {
    if (!dupExists) return false;
    var checked = document.querySelector('input[name="dupMode"]:checked');
    return !checked || checked.value === 'overwrite';
  }

  // Precomputed IEEE CRC32 table for offline STORE-mode ZIP builder
  var CRC_TABLE = new Uint32Array(256);
  for (var i = 0; i < 256; i++) {
    var c = i;
    for (var k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
    CRC_TABLE[i] = c >>> 0;
  }

  function crc32Bytes(u8) {
    var crc = 0xFFFFFFFF;
    for (var i = 0; i < u8.length; i++) {
      crc = CRC_TABLE[(crc ^ u8[i]) & 0xFF] ^ (crc >>> 8);
    }
    return (crc ^ 0xFFFFFFFF) >>> 0;
  }

  function writeU16(view, off, val) { view.setUint16(off, val & 0xFFFF, true); }
  function writeU32(view, off, val) { view.setUint32(off, val >>> 0, true); }

  function shouldSkipPath(path) {
    var lower = path.toLowerCase();
    var parts = lower.split('/');
    for (var i = 0; i < parts.length; i++) {
      var seg = parts[i];
      if (!seg) continue;
      if (seg === '__macosx' || seg === '.ds_store' || seg === 'thumbs.db' || seg === 'desktop.ini') return true;
    }
    return lower.endsWith('.tmp');
  }

  function buildStoreZip(entries, onProgress) {
    var encoder = new TextEncoder();
    var parts = [];
    var central = [];
    var offset = 0;

    function addNext(idx) {
      if (idx >= entries.length) {
        var cdSize = 0;
        for (var j = 0; j < central.length; j++) cdSize += central[j].length;
        var eocd = new Uint8Array(22);
        var ev = new DataView(eocd.buffer);
        writeU32(ev, 0, 0x06054B50);
        writeU16(ev, 4, 0);
        writeU16(ev, 6, 0);
        writeU16(ev, 8, entries.length);
        writeU16(ev, 10, entries.length);
        writeU32(ev, 12, cdSize);
        writeU32(ev, 16, offset);
        writeU16(ev, 20, 0);
        var allParts = parts.concat(central, [eocd]);
        return Promise.resolve(new Blob(allParts, { type: 'application/zip' }));
      }
      var item = entries[idx];
      var nameBytes = encoder.encode(item.path);
      return item.file.arrayBuffer().then(function (buf) {
        var data = new Uint8Array(buf);
        var crc = crc32Bytes(data);
        var size = data.length;

        var lh = new Uint8Array(30 + nameBytes.length);
        var lv = new DataView(lh.buffer);
        writeU32(lv, 0, 0x04034B50);
        writeU16(lv, 4, 20);
        writeU16(lv, 6, 0x0800); // UTF-8 filename flag
        writeU16(lv, 8, 0);      // STORE (no compression)
        writeU16(lv, 10, 0);
        writeU16(lv, 12, 0x5421);
        writeU32(lv, 14, crc);
        writeU32(lv, 18, size);
        writeU32(lv, 22, size);
        writeU16(lv, 26, nameBytes.length);
        writeU16(lv, 28, 0);
        lh.set(nameBytes, 30);

        var ch = new Uint8Array(46 + nameBytes.length);
        var cv = new DataView(ch.buffer);
        writeU32(cv, 0, 0x02014B50);
        writeU16(cv, 4, 20);
        writeU16(cv, 6, 20);
        writeU16(cv, 8, 0x0800); // UTF-8 filename flag
        writeU16(cv, 10, 0);
        writeU16(cv, 12, 0);
        writeU16(cv, 14, 0x5421);
        writeU32(cv, 16, crc);
        writeU32(cv, 20, size);
        writeU32(cv, 24, size);
        writeU16(cv, 28, nameBytes.length);
        writeU16(cv, 30, 0);
        writeU16(cv, 32, 0);
        writeU16(cv, 34, 0);
        writeU16(cv, 36, 0);
        writeU32(cv, 38, 0);
        writeU32(cv, 42, offset);
        ch.set(nameBytes, 46);

        parts.push(lh, data);
        central.push(ch);
        offset += lh.length + size;
        if (onProgress) onProgress(idx + 1, entries.length);
        return addNext(idx + 1);
      });
    }
    return addNext(0);
  }

  function readAllEntries(dirReader) {
    return new Promise(function (resolve, reject) {
      var results = [];
      function readBatch() {
        dirReader.readEntries(function (batch) {
          if (!batch || !batch.length) {
            resolve(results);
          } else {
            for (var i = 0; i < batch.length; i++) results.push(batch[i]);
            readBatch();
          }
        }, reject);
      }
      readBatch();
    });
  }

  function walkEntry(entry, prefix, out) {
    if (entry.isFile) {
      return new Promise(function (resolve, reject) {
        entry.file(function (file) {
          var rel = prefix ? (prefix + '/' + file.name) : file.name;
          if (!shouldSkipPath(rel)) out.push({ path: rel, file: file });
          resolve();
        }, reject);
      });
    }
    if (entry.isDirectory) {
      var nextPrefix = prefix ? (prefix + '/' + entry.name) : entry.name;
      return readAllEntries(entry.createReader()).then(function (children) {
        return children.reduce(function (chain, child) {
          return chain.then(function () { return walkEntry(child, nextPrefix, out); });
        }, Promise.resolve());
      });
    }
    return Promise.resolve();
  }

  function stripCommonRoot(rawEntries) {
    if (!rawEntries.length) return { name: '壁纸文件夹', entries: [] };
    var firstRoot = rawEntries[0].path.split('/')[0];
    var allSameRoot = rawEntries.every(function (e) {
      return e.path.indexOf(firstRoot + '/') === 0;
    });
    if (!allSameRoot) return { name: '壁纸文件夹', entries: rawEntries };
    var stripped = rawEntries.map(function (e) {
      return { path: e.path.slice(firstRoot.length + 1), file: e.file };
    });
    return { name: firstRoot, entries: stripped };
  }

  function tryFillTitleFromProjectJson(entries) {
    if ((titleInput.value || '').trim()) return;
    var pj = entries.find(function (e) { return e.path.toLowerCase() === 'project.json'; });
    if (!pj) return;
    pj.file.text().then(function (txt) {
      var clean = txt.replace(/^\uFEFF/, '');
      var data = JSON.parse(clean);
      if (data && data.title && !(titleInput.value || '').trim()) {
        titleInput.value = String(data.title).trim().slice(0, 64);
      }
      checkDuplicateTitle((titleInput.value || '').trim() || (data && data.title));
    }).catch(function () {});
  }

  try {
    var params = new URLSearchParams(location.search);
    var urlCode = (params.get('code') || '').replace(/\D/g, '').slice(0, 6);
    var saved = sessionStorage.getItem('loomwall_pair_code') || '';
    codeInput.value = urlCode || saved;
  } catch (e) {}

  function formatSize(bytes) {
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1048576) return (bytes / 1024).toFixed(1) + ' KB';
    return (bytes / 1048576).toFixed(2) + ' MB';
  }

  function showMsg(kind, text) {
    msgBox.className = 'msg show ' + kind;
    msgBox.textContent = text;
  }

  function clearMsg() {
    msgBox.className = 'msg';
    msgBox.textContent = '';
  }

  function syncUi() {
    var codeOk = codeInput.value.replace(/\D/g, '').length === 6;
    uploadBtn.disabled = busy || !codeOk || !selection;
    pickFolderBtn.disabled = busy;
    pickZipBtn.disabled = busy;
  }

  function setZipSelection(file) {
    clearMsg();
    if (!file) return;
    if (!/\.zip$/i.test(file.name)) {
      showMsg('err', '请选择 .zip 压缩包或直接拖入壁纸文件夹。');
      return;
    }
    if (file.size > MAX_BYTES) {
      showMsg('err', 'ZIP 文件超过 250 MB 限制。');
      return;
    }
    selection = { kind: 'zip', file: file, totalBytes: file.size };
    fileNameEl.textContent = file.name;
    fileSizeEl.textContent = formatSize(file.size);
    fileChip.classList.add('show');
    checkDuplicateTitle((titleInput.value || '').trim() || file.name.replace(/\.zip$/i, ''));
    syncUi();
  }

  function setFolderSelection(rawEntries) {
    clearMsg();
    if (!rawEntries || !rawEntries.length) {
      showMsg('err', '文件夹为空，未找到壁纸文件。');
      return;
    }
    var norm = stripCommonRoot(rawEntries);
    var entries = norm.entries;
    if (entries.length > MAX_FILES) {
      showMsg('err', '文件数量超过限制（' + entries.length + ' > ' + MAX_FILES + '）。');
      return;
    }
    var hasRootEntry = entries.some(function (e) {
      var lp = e.path.toLowerCase();
      return lp === 'index.html' || lp === 'project.json';
    });
    if (!hasRootEntry) {
      showMsg('err', '文件夹根目录未找到 index.html 或 project.json，请拖入单个壁纸项目文件夹。');
      return;
    }
    var total = 0;
    for (var i = 0; i < entries.length; i++) total += entries[i].file.size || 0;
    if (total > MAX_BYTES) {
      showMsg('err', '文件夹总大小超过 250 MB 限制（当前 ' + formatSize(total) + '）。');
      return;
    }
    selection = { kind: 'folder', name: norm.name, entries: entries, totalBytes: total };
    fileNameEl.textContent = '文件夹 · ' + norm.name + '（' + entries.length + ' 个文件）';
    fileSizeEl.textContent = formatSize(total);
    fileChip.classList.add('show');
    checkDuplicateTitle((titleInput.value || '').trim() || norm.name);
    tryFillTitleFromProjectJson(entries);
    syncUi();
  }

  codeInput.addEventListener('input', function () {
    var clean = codeInput.value.replace(/\D/g, '').slice(0, 6);
    if (codeInput.value !== clean) codeInput.value = clean;
    syncUi();
  });

  pickFolderBtn.addEventListener('click', function () {
    if (!busy) folderInput.click();
  });
  pickZipBtn.addEventListener('click', function () {
    if (!busy) zipInput.click();
  });

  zipInput.addEventListener('change', function () {
    if (zipInput.files && zipInput.files[0]) setZipSelection(zipInput.files[0]);
  });

  folderInput.addEventListener('change', function () {
    if (!folderInput.files || !folderInput.files.length) return;
    var list = [];
    for (var i = 0; i < folderInput.files.length; i++) {
      var f = folderInput.files[i];
      var rel = (f.webkitRelativePath || f.name).replace(/\\/g, '/');
      if (!shouldSkipPath(rel)) list.push({ path: rel, file: f });
    }
    setFolderSelection(list);
  });

  ['dragenter', 'dragover'].forEach(function (ev) {
    dropZone.addEventListener(ev, function (e) {
      e.preventDefault();
      e.stopPropagation();
      if (!busy) dropZone.classList.add('active');
    });
  });
  ['dragleave', 'drop'].forEach(function (ev) {
    dropZone.addEventListener(ev, function (e) {
      e.preventDefault();
      e.stopPropagation();
      dropZone.classList.remove('active');
    });
  });

  dropZone.addEventListener('drop', function (e) {
    if (busy) return;
    var dt = e.dataTransfer;
    if (!dt) return;
    var items = dt.items;
    if (items && items.length && typeof items[0].webkitGetAsEntry === 'function') {
      var rootEntries = [];
      for (var i = 0; i < items.length; i++) {
        var ent = items[i].webkitGetAsEntry();
        if (ent) rootEntries.push(ent);
      }
      if (rootEntries.length === 1 && rootEntries[0].isFile && /\.zip$/i.test(rootEntries[0].name)) {
        rootEntries[0].file(function (f) { setZipSelection(f); });
        return;
      }
      var hasDir = rootEntries.some(function (en) { return en.isDirectory; });
      if (hasDir || rootEntries.length > 1) {
        clearMsg();
        fileNameEl.textContent = '正在扫描文件夹…';
        fileSizeEl.textContent = '';
        fileChip.classList.add('show');
        var collected = [];
        rootEntries.reduce(function (chain, ent) {
          return chain.then(function () { return walkEntry(ent, '', collected); });
        }, Promise.resolve()).then(function () {
          setFolderSelection(collected);
        }).catch(function (err) {
          fileChip.classList.remove('show');
          showMsg('err', '读取文件夹失败：' + (err && err.message ? err.message : err));
        });
        return;
      }
    }
    if (dt.files && dt.files[0]) setZipSelection(dt.files[0]);
  });

  function sendBlob(blob, finalTitle, code) {
    progressLabel.textContent = '正在上传到手机…';
    barFill.style.width = '0%';
    progressPct.textContent = '0%';

    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/upload', true);
    xhr.setRequestHeader('Content-Type', 'application/zip');
    xhr.setRequestHeader('X-Pairing-Code', code);
    xhr.setRequestHeader('X-Wallpaper-Title', encodeURIComponent(finalTitle));
    xhr.setRequestHeader('X-Replace-Existing', currentReplaceMode() ? 'true' : 'false');

    xhr.upload.onprogress = function (e) {
      if (!e.lengthComputable) return;
      var pct = Math.min(99, Math.round((e.loaded / e.total) * 100));
      barFill.style.width = pct + '%';
      progressPct.textContent = pct + '%';
      if (pct >= 99) progressLabel.textContent = '手机正在导入…';
    };

    xhr.onload = function () {
      busy = false;
      uploadBtn.textContent = '发送到手机';
      var data = {};
      try { data = JSON.parse(xhr.responseText || '{}'); } catch (e) {}
      if (xhr.status >= 200 && xhr.status < 300 && data.ok) {
        try { sessionStorage.setItem('loomwall_pair_code', code); } catch (e) {}
        barFill.style.width = '100%';
        progressPct.textContent = '100%';
        progressLabel.textContent = '完成';
        showMsg('ok', (data.replaced ? '已覆盖更新「' : '已导入「') + (data.title || finalTitle) + '」（' + formatSize(data.sizeBytes || blob.size) + '），可在手机壁纸库查看。');
        selection = null;
        dupExists = false;
        dupBox.classList.remove('show');
        folderInput.value = '';
        zipInput.value = '';
        fileChip.classList.remove('show');
      } else {
        progressWrap.classList.remove('show');
        showMsg('err', '上传失败：' + (data.error || ('HTTP ' + xhr.status)));
      }
      syncUi();
    };

    xhr.onerror = function () {
      busy = false;
      uploadBtn.textContent = '发送到手机';
      progressWrap.classList.remove('show');
      showMsg('err', '网络连接失败，请确认手机停留在织影壁纸且与电脑在同一 Wi-Fi。');
      syncUi();
    };

    xhr.send(blob);
  }

  uploadBtn.addEventListener('click', function () {
    if (!selection || busy) return;
    var code = codeInput.value.replace(/\D/g, '');
    if (code.length !== 6) {
      showMsg('err', '请输入手机「配对」页显示的 6 位配对码。');
      return;
    }
    var rawTitle = (titleInput.value || '').trim();
    var defaultTitle = selection.kind === 'folder'
      ? selection.name
      : selection.file.name.replace(/\.zip$/i, '');
    var finalTitle = rawTitle || defaultTitle;

    busy = true;
    clearMsg();
    progressWrap.classList.add('show');
    barFill.style.width = '0%';
    progressPct.textContent = '0%';
    uploadBtn.textContent = '处理中…';
    syncUi();

    if (selection.kind === 'zip') {
      uploadBtn.textContent = '发送中…';
      sendBlob(selection.file, finalTitle, code);
      return;
    }

    progressLabel.textContent = '正在离线打包文件夹…';
    buildStoreZip(selection.entries, function (done, total) {
      var pct = Math.round((done / total) * 100);
      barFill.style.width = pct + '%';
      progressPct.textContent = pct + '%';
    }).then(function (zipBlob) {
      uploadBtn.textContent = '发送中…';
      sendBlob(zipBlob, finalTitle, code);
    }).catch(function (err) {
      busy = false;
      uploadBtn.textContent = '发送到手机';
      progressWrap.classList.remove('show');
      showMsg('err', '打包文件夹失败：' + (err && err.message ? err.message : err));
      syncUi();
    });
  });

  syncUi();
})();
</script>
</body>
</html>"""
    }

    private fun escapeHtml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
}
