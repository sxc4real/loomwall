using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using Microsoft.Win32;

namespace LoomWallSender
{
    public static class WeScanner
    {
        private static readonly string[] PreviewCandidates = new[]
        {
            "preview.jpg", "preview.jpeg", "preview.png", "preview.webp", "preview.gif", "default.webp"
        };

        public static List<string> FindSteamLibraries()
        {
            var libs = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            string steamPath = null;
            try
            {
                using (var key = Registry.CurrentUser.OpenSubKey(@"Software\Valve\Steam"))
                {
                    if (key != null) steamPath = key.GetValue("SteamPath") as string;
                }
            }
            catch { }
            if (string.IsNullOrEmpty(steamPath))
            {
                try
                {
                    using (var key = Registry.LocalMachine.OpenSubKey(@"SOFTWARE\WOW6432Node\Valve\Steam"))
                    {
                        if (key != null) steamPath = key.GetValue("InstallPath") as string;
                    }
                }
                catch { }
            }

            if (!string.IsNullOrEmpty(steamPath))
            {
                steamPath = steamPath.Replace('/', '\\');
                if (Directory.Exists(steamPath)) libs.Add(steamPath);

                string vdf = Path.Combine(steamPath, "steamapps", "libraryfolders.vdf");
                if (File.Exists(vdf))
                {
                    try
                    {
                        string text = File.ReadAllText(vdf, Encoding.UTF8);
                        var matches = Regex.Matches(text, "\"path\"\\s+\"([^\"]+)\"", RegexOptions.IgnoreCase);
                        foreach (Match m in matches)
                        {
                            string p = m.Groups[1].Value.Replace(@"\\", @"\").Replace('/', '\\');
                            if (Directory.Exists(p)) libs.Add(p);
                        }
                    }
                    catch { }
                }
            }

            foreach (var drv in DriveInfo.GetDrives())
            {
                try
                {
                    if (!drv.IsReady) continue;
                    string[] guesses = new[]
                    {
                        Path.Combine(drv.RootDirectory.FullName, "SteamLibrary"),
                        Path.Combine(drv.RootDirectory.FullName, "Steam"),
                        Path.Combine(drv.RootDirectory.FullName, @"Program Files (x86)\Steam"),
                        Path.Combine(drv.RootDirectory.FullName, @"Program Files\Steam")
                    };
                    foreach (var g in guesses)
                    {
                        if (Directory.Exists(Path.Combine(g, "steamapps"))) libs.Add(g);
                    }
                }
                catch { }
            }

            return new List<string>(libs);
        }

        public static List<WallpaperEntry> ScanAll(string customDir)
        {
            var seenDirs = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var results = new List<WallpaperEntry>();

            var scanRoots = new List<Tuple<string, string>>();
            foreach (var lib in FindSteamLibraries())
            {
                string myProj = Path.Combine(lib, "steamapps", "common", "wallpaper_engine", "projects", "myprojects");
                if (Directory.Exists(myProj)) scanRoots.Add(Tuple.Create(myProj, "local"));

                string wsDir = Path.Combine(lib, "steamapps", "workshop", "content", "431960");
                if (Directory.Exists(wsDir)) scanRoots.Add(Tuple.Create(wsDir, "workshop"));
            }

            if (!string.IsNullOrEmpty(customDir) && Directory.Exists(customDir))
            {
                if (File.Exists(Path.Combine(customDir, "project.json")))
                {
                    TryAddWallpaper(customDir, "external", seenDirs, results);
                }
                else
                {
                    scanRoots.Add(Tuple.Create(customDir, "external"));
                }
            }

            foreach (var root in scanRoots)
            {
                string[] subDirs;
                try { subDirs = Directory.GetDirectories(root.Item1); }
                catch { continue; }
                foreach (var dir in subDirs)
                {
                    TryAddWallpaper(dir, root.Item2, seenDirs, results);
                }
            }

            results.Sort((a, b) => b.ModifiedAt.CompareTo(a.ModifiedAt));
            return results;
        }

        public static WallpaperEntry InspectSingleFolder(string dir)
        {
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var list = new List<WallpaperEntry>();
            TryAddWallpaper(dir, "external", seen, list);
            if (list.Count > 0) return list[0];
            if (File.Exists(Path.Combine(dir, "index.html")))
            {
                return new WallpaperEntry
                {
                    Id = dir.GetHashCode().ToString("x8"),
                    Title = Path.GetFileName(dir.TrimEnd('\\', '/')),
                    FolderPath = dir,
                    PreviewPath = FindPreview(dir, null),
                    Source = "external",
                    SizeBytes = ComputeDirectorySize(dir),
                    ModifiedAt = Directory.GetLastWriteTime(dir)
                };
            }
            return null;
        }

        private static void TryAddWallpaper(string dir, string source, HashSet<string> seenDirs, List<WallpaperEntry> results)
        {
            try
            {
                string full = Path.GetFullPath(dir);
                if (!seenDirs.Add(full)) return;

                string pjPath = Path.Combine(full, "project.json");
                if (!File.Exists(pjPath)) return;

                string raw = File.ReadAllText(pjPath, Encoding.UTF8);
                if (raw.Length > 0 && raw[0] == '\uFEFF') raw = raw.Substring(1);

                // Strictly parse ONLY top-level JSON string fields so nested
                // general.properties.*.type ("slider"/"bool"/"combo") never shadow top-level "type": "web".
                var top = ExtractTopLevelStrings(raw);

                string type;
                top.TryGetValue("type", out type);
                if (!string.Equals(type, "web", StringComparison.OrdinalIgnoreCase)) return;

                string entryFile;
                top.TryGetValue("file", out entryFile);
                if (string.IsNullOrWhiteSpace(entryFile)) entryFile = "index.html";
                if (!File.Exists(Path.Combine(full, entryFile.Replace('/', '\\')))) return;

                string title;
                top.TryGetValue("title", out title);
                if (string.IsNullOrWhiteSpace(title)) title = Path.GetFileName(full);

                string previewRel;
                top.TryGetValue("preview", out previewRel);
                string previewPath = FindPreview(full, previewRel);

                results.Add(new WallpaperEntry
                {
                    Id = Path.GetFileName(full) + "_" + source,
                    Title = title.Trim(),
                    FolderPath = full,
                    PreviewPath = previewPath,
                    Source = source,
                    SizeBytes = ComputeDirectorySize(full),
                    ModifiedAt = Directory.GetLastWriteTime(pjPath)
                });
            }
            catch { }
        }

        private static Dictionary<string, string> ExtractTopLevelStrings(string json)
        {
            var dict = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            if (string.IsNullOrEmpty(json)) return dict;

            int i = 0;
            int n = json.Length;
            int objDepth = 0;
            int arrDepth = 0;
            string pendingKey = null;
            bool expectValue = false;

            while (i < n)
            {
                char c = json[i];
                if (char.IsWhiteSpace(c)) { i++; continue; }

                if (c == '{')
                {
                    objDepth++;
                    if (objDepth > 1 && expectValue) { pendingKey = null; expectValue = false; }
                    i++;
                    continue;
                }
                if (c == '}')
                {
                    objDepth--;
                    if (objDepth <= 0) break;
                    i++;
                    continue;
                }
                if (c == '[')
                {
                    arrDepth++;
                    if (objDepth == 1 && expectValue) { pendingKey = null; expectValue = false; }
                    i++;
                    continue;
                }
                if (c == ']')
                {
                    if (arrDepth > 0) arrDepth--;
                    i++;
                    continue;
                }
                if (c == '"')
                {
                    string s = ReadJsonString(json, ref i);
                    if (objDepth == 1 && arrDepth == 0)
                    {
                        if (!expectValue)
                        {
                            pendingKey = s;
                        }
                        else if (pendingKey != null)
                        {
                            if (!dict.ContainsKey(pendingKey)) dict[pendingKey] = s;
                            pendingKey = null;
                            expectValue = false;
                        }
                    }
                    continue;
                }
                if (objDepth == 1 && arrDepth == 0)
                {
                    if (c == ':' && pendingKey != null)
                    {
                        expectValue = true;
                        i++;
                        continue;
                    }
                    if (c == ',')
                    {
                        pendingKey = null;
                        expectValue = false;
                        i++;
                        continue;
                    }
                    if (expectValue)
                    {
                        // Non-string scalar value (number/bool/null)
                        pendingKey = null;
                        expectValue = false;
                    }
                }
                i++;
            }
            return dict;
        }

        private static string ReadJsonString(string json, ref int i)
        {
            var sb = new StringBuilder();
            i++; // skip opening quote
            int n = json.Length;
            while (i < n)
            {
                char c = json[i++];
                if (c == '"') break;
                if (c == '\\' && i < n)
                {
                    char esc = json[i++];
                    switch (esc)
                    {
                        case '"': sb.Append('"'); break;
                        case '\\': sb.Append('\\'); break;
                        case '/': sb.Append('/'); break;
                        case 'b': sb.Append('\b'); break;
                        case 'f': sb.Append('\f'); break;
                        case 'n': sb.Append('\n'); break;
                        case 'r': sb.Append('\r'); break;
                        case 't': sb.Append('\t'); break;
                        case 'u':
                            if (i + 4 <= n)
                            {
                                string hex = json.Substring(i, 4);
                                int code;
                                if (int.TryParse(hex, System.Globalization.NumberStyles.HexNumber, null, out code))
                                {
                                    sb.Append((char)code);
                                    i += 4;
                                }
                            }
                            break;
                        default: sb.Append(esc); break;
                    }
                }
                else
                {
                    sb.Append(c);
                }
            }
            return sb.ToString();
        }

        private static string FindPreview(string dir, string declaredRel)
        {
            if (!string.IsNullOrEmpty(declaredRel))
            {
                string cand = Path.Combine(dir, declaredRel.Replace('/', '\\'));
                if (File.Exists(cand)) return cand;
            }
            foreach (var name in PreviewCandidates)
            {
                string cand = Path.Combine(dir, name);
                if (File.Exists(cand)) return cand;
            }
            return null;
        }

        public static long ComputeDirectorySize(string dir)
        {
            long sum = 0;
            try
            {
                foreach (var f in Directory.EnumerateFiles(dir, "*", SearchOption.AllDirectories))
                {
                    try { sum += new FileInfo(f).Length; } catch { }
                }
            }
            catch { }
            return sum;
        }
    }
}
