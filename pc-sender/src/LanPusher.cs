using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;

namespace LoomWallSender
{
    public class PushResult
    {
        public bool Ok { get; set; }
        public bool Replaced { get; set; }
        public string Title { get; set; }
        public string Error { get; set; }
        public long SizeBytes { get; set; }
    }

    public static class LanPusher
    {
        public const int DiscoveryPort = 38471;
        public const int DefaultHttpPort = 38470;

        public static void CleanupOrphanTempZips()
        {
            try
            {
                string temp = Path.GetTempPath();
                foreach (var f in Directory.EnumerateFiles(temp, "loomwall_send_*.zip"))
                {
                    try { File.Delete(f); } catch { }
                }
            }
            catch { }
        }

        public static List<PhoneDevice> DiscoverDevices(int timeoutMs = 1500)
        {
            var found = new Dictionary<string, PhoneDevice>(StringComparer.OrdinalIgnoreCase);
            using (var udp = new UdpClient())
            {
                udp.EnableBroadcast = true;
                udp.Client.ReceiveTimeout = 350;
                byte[] probe = Encoding.UTF8.GetBytes("LOOMWALL_DISCOVER");

                var targets = new HashSet<string> { "255.255.255.255" };
                try
                {
                    foreach (var ip in Dns.GetHostAddresses(Dns.GetHostName()))
                    {
                        if (ip.AddressFamily != AddressFamily.InterNetwork) continue;
                        var b = ip.GetAddressBytes();
                        if (b[0] == 127) continue;
                        targets.Add(string.Format("{0}.{1}.{2}.255", b[0], b[1], b[2]));
                    }
                }
                catch { }

                foreach (var t in targets)
                {
                    try { udp.Send(probe, probe.Length, new IPEndPoint(IPAddress.Parse(t), DiscoveryPort)); }
                    catch { }
                }

                var deadline = Environment.TickCount + timeoutMs;
                while (Environment.TickCount < deadline)
                {
                    try
                    {
                        var remote = new IPEndPoint(IPAddress.Any, 0);
                        byte[] data = udp.Receive(ref remote);
                        string json = Encoding.UTF8.GetString(data);
                        if (!json.Contains("\"loomwall\"")) continue;

                        string host = JsonStr(json, "host");
                        if (string.IsNullOrEmpty(host)) host = remote.Address.ToString();
                        int port = JsonInt(json, "port", DefaultHttpPort);
                        string name = JsonStr(json, "name");
                        string ver = JsonStr(json, "version");

                        string key = host + ":" + port;
                        found[key] = new PhoneDevice
                        {
                            Host = host,
                            Port = port,
                            Name = string.IsNullOrEmpty(name) ? host : name,
                            Version = ver
                        };
                    }
                    catch (SocketException)
                    {
                        // receive timeout tick
                    }
                    catch
                    {
                        break;
                    }
                }
            }
            return new List<PhoneDevice>(found.Values);
        }

        public static bool CheckTitleExists(string host, int port, string title, out string existingTitle)
        {
            existingTitle = title;
            try
            {
                string url = string.Format("http://{0}:{1}/api/check-title?title={2}",
                    host.Trim(), port, Uri.EscapeDataString(title ?? ""));
                var req = (HttpWebRequest)WebRequest.Create(url);
                req.Method = "GET";
                req.Timeout = 2500;
                req.ReadWriteTimeout = 2500;
                using (var resp = (HttpWebResponse)req.GetResponse())
                using (var sr = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
                {
                    string json = sr.ReadToEnd();
                    bool exists = Regex.IsMatch(json, "\"exists\"\\s*:\\s*true", RegexOptions.IgnoreCase);
                    string t = JsonStr(json, "title");
                    if (!string.IsNullOrEmpty(t)) existingTitle = t;
                    return exists;
                }
            }
            catch
            {
                return false;
            }
        }

        public static string PackFolderToTempZip(string folderPath, Action<int, int> onProgress)
        {
            string tmpZip = Path.Combine(Path.GetTempPath(), "loomwall_send_" + Guid.NewGuid().ToString("N").Substring(0, 10) + ".zip");
            string root = Path.GetFullPath(folderPath).TrimEnd('\\', '/') + Path.DirectorySeparatorChar;
            var files = new List<string>();
            foreach (var f in Directory.EnumerateFiles(folderPath, "*", SearchOption.AllDirectories))
            {
                string lower = f.ToLowerInvariant();
                if (lower.EndsWith(".tmp") || lower.EndsWith("thumbs.db") || lower.EndsWith(".ds_store") || lower.Contains("\\__macosx\\"))
                    continue;
                files.Add(f);
            }
            if (files.Count == 0) throw new InvalidOperationException("文件夹为空");

            using (var fs = File.Create(tmpZip))
            using (var za = new ZipArchive(fs, ZipArchiveMode.Create, false, Encoding.UTF8))
            {
                int done = 0;
                foreach (var fp in files)
                {
                    string rel = fp.Substring(root.Length).Replace('\\', '/');
                    var entry = za.CreateEntry(rel, CompressionLevel.NoCompression);
                    using (var es = entry.Open())
                    using (var src = File.OpenRead(fp))
                    {
                        src.CopyTo(es);
                    }
                    done++;
                    if (onProgress != null) onProgress(done, files.Count);
                }
            }
            return tmpZip;
        }

        public static PushResult UploadZip(
            string zipPath,
            string title,
            string host,
            int port,
            string pairCode,
            bool replaceExisting,
            Action<int> onUploadPercent)
        {
            try
            {
                var fi = new FileInfo(zipPath);
                if (!fi.Exists || fi.Length <= 0)
                    return new PushResult { Ok = false, Error = "ZIP 文件为空" };
                if (fi.Length > 250L * 1024L * 1024L)
                    return new PushResult { Ok = false, Error = "文件超过 250 MB 上限" };

                string url = string.Format("http://{0}:{1}/api/upload", host.Trim(), port);
                var req = (HttpWebRequest)WebRequest.Create(url);
                req.Method = "POST";
                req.ContentType = "application/zip";
                req.ContentLength = fi.Length;
                req.Timeout = 120000;
                req.ReadWriteTimeout = 120000;
                req.AllowWriteStreamBuffering = false;
                req.Headers["X-Pairing-Code"] = (pairCode ?? "").Trim();
                req.Headers["X-Wallpaper-Title"] = Uri.EscapeDataString(title ?? "网页壁纸");
                req.Headers["X-Replace-Existing"] = replaceExisting ? "true" : "false";

                using (var reqStream = req.GetRequestStream())
                using (var src = File.OpenRead(zipPath))
                {
                    byte[] buf = new byte[64 * 1024];
                    long sent = 0;
                    int lastPct = -1;
                    int n;
                    while ((n = src.Read(buf, 0, buf.Length)) > 0)
                    {
                        reqStream.Write(buf, 0, n);
                        sent += n;
                        int pct = (int)Math.Min(99, (sent * 100L) / fi.Length);
                        if (pct != lastPct)
                        {
                            lastPct = pct;
                            if (onUploadPercent != null) onUploadPercent(pct);
                        }
                    }
                    reqStream.Flush();
                }

                using (var resp = (HttpWebResponse)req.GetResponse())
                using (var sr = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
                {
                    string json = sr.ReadToEnd();
                    if (onUploadPercent != null) onUploadPercent(100);
                    bool replaced = Regex.IsMatch(json, "\"replaced\"\\s*:\\s*true", RegexOptions.IgnoreCase);
                    string rTitle = JsonStr(json, "title");
                    return new PushResult
                    {
                        Ok = true,
                        Replaced = replaced,
                        Title = string.IsNullOrEmpty(rTitle) ? title : rTitle,
                        SizeBytes = fi.Length
                    };
                }
            }
            catch (WebException wex)
            {
                string errMsg = wex.Message;
                try
                {
                    if (wex.Response != null)
                    {
                        using (var sr = new StreamReader(wex.Response.GetResponseStream(), Encoding.UTF8))
                        {
                            string body = sr.ReadToEnd();
                            string e = JsonStr(body, "error");
                            if (!string.IsNullOrEmpty(e)) errMsg = e;
                        }
                    }
                }
                catch { }
                return new PushResult { Ok = false, Error = errMsg };
            }
            catch (Exception ex)
            {
                return new PushResult { Ok = false, Error = ex.Message };
            }
        }

        private static string JsonStr(string json, string key)
        {
            var m = Regex.Match(json, "\"" + Regex.Escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", RegexOptions.IgnoreCase);
            if (!m.Success) return "";
            try { return Regex.Unescape(m.Groups[1].Value); }
            catch { return m.Groups[1].Value; }
        }

        private static int JsonInt(string json, string key, int def)
        {
            var m = Regex.Match(json, "\"" + Regex.Escape(key) + "\"\\s*:\\s*(\\d+)", RegexOptions.IgnoreCase);
            int val;
            return m.Success && int.TryParse(m.Groups[1].Value, out val) ? val : def;
        }
    }
}
