using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Runtime.Serialization;
using System.Runtime.Serialization.Json;
using System.Text;
using System.Windows.Media;

namespace LoomWallSender
{
    public class WallpaperEntry : INotifyPropertyChanged
    {
        public string Id { get; set; }
        public string Title { get; set; }
        public string FolderPath { get; set; }
        public string PreviewPath { get; set; }
        public string Source { get; set; } // "local" | "workshop" | "external"
        public string SourceLabel { get { return Source == "workshop" ? "工坊" : (Source == "external" ? "外部" : "本地"); } }
        public long SizeBytes { get; set; }
        public DateTime ModifiedAt { get; set; }
        public string SizeLabel { get { return FormatSize(SizeBytes); } }

        private bool _isSelected;
        public bool IsSelected
        {
            get { return _isSelected; }
            set { if (_isSelected != value) { _isSelected = value; OnChanged("IsSelected"); } }
        }

        private ImageSource _thumbnail;
        public ImageSource Thumbnail
        {
            get { return _thumbnail; }
            set { _thumbnail = value; OnChanged("Thumbnail"); }
        }

        public event PropertyChangedEventHandler PropertyChanged;
        private void OnChanged(string name)
        {
            var h = PropertyChanged;
            if (h != null) h(this, new PropertyChangedEventArgs(name));
        }

        public static string FormatSize(long bytes)
        {
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1024 * 1024) return (bytes / 1024.0).ToString("0.0") + " KB";
            return (bytes / (1024.0 * 1024.0)).ToString("0.0") + " MB";
        }
    }

    public class PhoneDevice
    {
        public string Name { get; set; }
        public string Host { get; set; }
        public int Port { get; set; }
        public string Version { get; set; }
        public override string ToString()
        {
            string label = string.IsNullOrEmpty(Name) ? Host : Name;
            return string.Format("{0} · {1}", label, Host);
        }
    }

    public class ThemePalette
    {
        public string Id { get; set; }
        public string Name { get; set; }
        public bool IsDark { get; set; }
        public Color Bg { get; set; }
        public Color Sidebar { get; set; }
        public Color Surface { get; set; }
        public Color SurfaceHigh { get; set; }
        public Color Border { get; set; }
        public Color TextPrimary { get; set; }
        public Color TextSecondary { get; set; }
        public Color TextTertiary { get; set; }
        public Color Accent { get; set; }
        public Color OnAccent { get; set; }

        public static Color Hex(string hex)
        {
            return (Color)ColorConverter.ConvertFromString(hex);
        }

        public static readonly ThemePalette Obsidian = new ThemePalette
        {
            Id = "obsidian", Name = "曜石", IsDark = true,
            Bg = Hex("#09090B"), Sidebar = Hex("#0F0F12"), Surface = Hex("#141417"), SurfaceHigh = Hex("#1E1E22"),
            Border = Hex("#26FFFFFF"), TextPrimary = Hex("#F5F5F7"), TextSecondary = Hex("#9C9CA4"), TextTertiary = Hex("#63636B"),
            Accent = Hex("#FFFFFF"), OnAccent = Hex("#0A0A0C")
        };

        public static readonly ThemePalette Daylight = new ThemePalette
        {
            Id = "daylight", Name = "素白", IsDark = false,
            Bg = Hex("#F5F5F7"), Sidebar = Hex("#EFEFF2"), Surface = Hex("#FFFFFF"), SurfaceHigh = Hex("#E8E8ED"),
            Border = Hex("#1F000000"), TextPrimary = Hex("#111113"), TextSecondary = Hex("#5D5D66"), TextTertiary = Hex("#8E8E98"),
            Accent = Hex("#111113"), OnAccent = Hex("#FFFFFF")
        };

        public static readonly ThemePalette WarmStone = new ThemePalette
        {
            Id = "stone", Name = "暖岩", IsDark = true,
            Bg = Hex("#131210"), Sidebar = Hex("#171613"), Surface = Hex("#1D1B18"), SurfaceHigh = Hex("#282521"),
            Border = Hex("#28EFE8DC"), TextPrimary = Hex("#F0EAE0"), TextSecondary = Hex("#A89F92"), TextTertiary = Hex("#71695E"),
            Accent = Hex("#EAE1D2"), OnAccent = Hex("#161412")
        };

        public static readonly ThemePalette Crimson = new ThemePalette
        {
            Id = "crimson", Name = "绯点", IsDark = true,
            Bg = Hex("#0C0C0D"), Sidebar = Hex("#111113"), Surface = Hex("#161618"), SurfaceHigh = Hex("#212124"),
            Border = Hex("#22FFFFFF"), TextPrimary = Hex("#F7F7F8"), TextSecondary = Hex("#9A9AA1"), TextTertiary = Hex("#5F5F66"),
            Accent = Hex("#E0343A"), OnAccent = Hex("#FFFFFF")
        };

        public static readonly ThemePalette[] All = new[] { Obsidian, Daylight, WarmStone, Crimson };

        public static ThemePalette ById(string id)
        {
            foreach (var p in All) if (string.Equals(p.Id, id, StringComparison.OrdinalIgnoreCase)) return p;
            return Crimson;
        }
    }

    [DataContract]
    public class SenderConfig
    {
        [DataMember] public string Host { get; set; }
        [DataMember] public int Port { get; set; }
        [DataMember] public string PairCode { get; set; }
        [DataMember] public string ThemeId { get; set; }
        [DataMember] public string ReplaceMode { get; set; } // "ask" | "overwrite" | "copy"
        [DataMember] public string CustomWeDir { get; set; }

        public SenderConfig()
        {
            Host = "";
            Port = 38470;
            PairCode = "";
            ThemeId = "crimson";
            ReplaceMode = "ask";
            CustomWeDir = "";
        }

        private static string ConfigPath
        {
            get
            {
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "LoomWallSender");
                Directory.CreateDirectory(dir);
                return Path.Combine(dir, "config.json");
            }
        }

        public static SenderConfig Load()
        {
            try
            {
                string p = ConfigPath;
                if (!File.Exists(p)) return new SenderConfig();
                using (var fs = File.OpenRead(p))
                {
                    var ser = new DataContractJsonSerializer(typeof(SenderConfig));
                    var cfg = ser.ReadObject(fs) as SenderConfig;
                    if (cfg == null) return new SenderConfig();
                    if (cfg.Port <= 0) cfg.Port = 38470;
                    if (string.IsNullOrEmpty(cfg.ThemeId)) cfg.ThemeId = "crimson";
                    if (string.IsNullOrEmpty(cfg.ReplaceMode)) cfg.ReplaceMode = "ask";
                    return cfg;
                }
            }
            catch
            {
                return new SenderConfig();
            }
        }

        public void Save()
        {
            try
            {
                using (var fs = File.Create(ConfigPath))
                {
                    var ser = new DataContractJsonSerializer(typeof(SenderConfig));
                    ser.WriteObject(fs, this);
                }
            }
            catch { }
        }
    }
}
