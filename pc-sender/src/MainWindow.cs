using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Shell;

namespace LoomWallSender
{
    public class MainWindow : Window
    {
        [DllImport("dwmapi.dll")]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

        private readonly SenderConfig _cfg;
        private ThemePalette _palette;

        private readonly List<WallpaperEntry> _allItems = new List<WallpaperEntry>();
        private readonly ObservableCollection<WallpaperEntry> _visibleItems = new ObservableCollection<WallpaperEntry>();
        private readonly HashSet<string> _selectedIds = new HashSet<string>();

        private string _sourceFilter = "all"; // "all" | "local" | "workshop"
        private string _sortMode = "time";    // "time" | "name" | "size"
        private bool _busy;
        private bool _cancelledDuplicate;

        // UI references
        private Border _rootBorder;
        private Grid _topBar;
        private Border _sideBar;
        private TextBlock _countText;
        private TextBox _searchBox;
        private TextBlock _searchPlaceholder;
        private Button _sortBtn;
        private readonly Dictionary<string, Button> _filterButtons = new Dictionary<string, Button>();
        private readonly Dictionary<string, Border> _themeDots = new Dictionary<string, Border>();

        private ComboBox _deviceCombo;
        private TextBox _hostBox;
        private TextBlock _hostPlaceholder;
        private TextBox _portBox;
        private TextBox _codeBox;
        private TextBlock _codePlaceholder;
        private Ellipse _connDot;
        private TextBlock _connText;
        private Button _scanBtn;
        private ComboBox _replaceCombo;
        private TextBlock _selectionText;
        private TextBlock _selectionSizeText;
        private Button _sendBtn;
        private ProgressBar _progressBar;
        private TextBlock _statusText;
        private Border _dropZone;
        private Rectangle _dropDashRect;
        private ItemsControl _grid;
        private ScrollViewer _galleryScroll;
        private TextBlock _emptyText;
        private Border _logoBox;
        private Border _logoFrameStroke;
        private System.Windows.Shapes.Path _logoWave1;
        private System.Windows.Shapes.Path _logoWave2;
        private readonly List<PhoneDevice> _devices = new List<PhoneDevice>();
        private bool _suppressDeviceSelection;

        private static SolidColorBrush B(Color c) { var b = new SolidColorBrush(c); b.Freeze(); return b; }

        public MainWindow()
        {
            _cfg = SenderConfig.Load();
            _palette = ThemePalette.ById(_cfg.ThemeId);

            Title = "织影传图 · LoomWall Sender";
            Width = 1180;
            Height = 770;
            MinWidth = 900;
            MinHeight = 600;
            WindowStartupLocation = WindowStartupLocation.CenterScreen;
            WindowStyle = WindowStyle.None;
            AllowsTransparency = false;
            ResizeMode = ResizeMode.CanResize;
            AllowDrop = true;
            FontFamily = new FontFamily("Microsoft YaHei UI, Segoe UI, sans-serif");
            UseLayoutRounding = true;
            SnapsToDevicePixels = true;

            WindowChrome.SetWindowChrome(this, new WindowChrome
            {
                CaptionHeight = 0,
                CornerRadius = new CornerRadius(0),
                GlassFrameThickness = new Thickness(0),
                ResizeBorderThickness = new Thickness(6),
                UseAeroCaptionButtons = false
            });

            RegisterSharedStyles();
            ApplyThemeResources(_palette);

            Drop += OnWindowDrop;
            DragOver += OnWindowDragOver;
            DragLeave += (s, e) => UpdateDropZoneHighlight(false);
            StateChanged += (s, e) =>
            {
                _rootBorder.BorderThickness = WindowState == WindowState.Maximized ? new Thickness(0) : new Thickness(1);
            };
            Loaded += (s, e) =>
            {
                ApplyWindowFrameAttributes();
                Task.Run(() => LanPusher.CleanupOrphanTempZips());
                RefreshLibrary();
                ScanDevicesAsync();
            };

            BuildUi();
            UpdateThemeVisuals();
        }

        private void RegisterSharedStyles()
        {
            // Minimal rounded ScrollBar style for both dark and light themes
            string sbXaml = @"
<ControlTemplate xmlns='http://schemas.microsoft.com/winfx/2006/xaml/presentation'
                 xmlns:x='http://schemas.microsoft.com/winfx/2006/xaml'
                 TargetType='{x:Type ScrollBar}'>
    <Grid Background='Transparent' SnapsToDevicePixels='True'>
        <Track x:Name='PART_Track' IsDirectionReversed='True' Margin='1,4,1,4'>
            <Track.DecreaseRepeatButton>
                <RepeatButton Command='{x:Static ScrollBar.PageUpCommand}' Opacity='0' Focusable='False'/>
            </Track.DecreaseRepeatButton>
            <Track.IncreaseRepeatButton>
                <RepeatButton Command='{x:Static ScrollBar.PageDownCommand}' Opacity='0' Focusable='False'/>
            </Track.IncreaseRepeatButton>
            <Track.Thumb>
                <Thumb>
                    <Thumb.Template>
                        <ControlTemplate TargetType='{x:Type Thumb}'>
                            <Border CornerRadius='3' Background='{DynamicResource ScrollThumbBrush}'/>
                        </ControlTemplate>
                    </Thumb.Template>
                </Thumb>
            </Track.Thumb>
        </Track>
    </Grid>
</ControlTemplate>";
            var sbStyle = new Style(typeof(ScrollBar));
            sbStyle.Setters.Add(new Setter(ScrollBar.BackgroundProperty, Brushes.Transparent));
            sbStyle.Setters.Add(new Setter(ScrollBar.WidthProperty, 7.0));
            sbStyle.Setters.Add(new Setter(ScrollBar.MinWidthProperty, 7.0));
            sbStyle.Setters.Add(new Setter(Control.BorderThicknessProperty, new Thickness(0)));
            sbStyle.Setters.Add(new Setter(Control.TemplateProperty, (ControlTemplate)System.Windows.Markup.XamlReader.Parse(sbXaml)));
            Resources[typeof(ScrollBar)] = sbStyle;

            // Minimal ComboBoxItem style
            var cbiStyle = new Style(typeof(ComboBoxItem));
            cbiStyle.Setters.Add(new Setter(Control.PaddingProperty, new Thickness(10, 7, 10, 7)));
            cbiStyle.Setters.Add(new Setter(Control.FontSizeProperty, 12.0));
            cbiStyle.Setters.Add(new Setter(Control.ForegroundProperty, new DynamicResourceExtension("TextPrimaryBrush")));
            cbiStyle.Setters.Add(new Setter(Control.BackgroundProperty, Brushes.Transparent));
            cbiStyle.Setters.Add(new Setter(FrameworkElement.CursorProperty, Cursors.Hand));

            var cbiTpl = new ControlTemplate(typeof(ComboBoxItem));
            var cbiBd = new FrameworkElementFactory(typeof(Border));
            cbiBd.Name = "ItemBd";
            cbiBd.SetValue(Border.CornerRadiusProperty, new CornerRadius(7));
            cbiBd.SetValue(Border.MarginProperty, new Thickness(3, 1, 3, 1));
            cbiBd.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });
            cbiBd.SetBinding(Border.PaddingProperty, new Binding("Padding") { RelativeSource = RelativeSource.TemplatedParent });
            var cbiCp = new FrameworkElementFactory(typeof(ContentPresenter));
            cbiCp.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
            cbiBd.AppendChild(cbiCp);
            cbiTpl.VisualTree = cbiBd;

            var cbiHover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            cbiHover.Setters.Add(new Setter(Border.BackgroundProperty, new DynamicResourceExtension("SurfaceHighBrush"), "ItemBd"));
            var cbiSel = new Trigger { Property = ComboBoxItem.IsSelectedProperty, Value = true };
            cbiSel.Setters.Add(new Setter(Border.BackgroundProperty, new DynamicResourceExtension("AccentSoftBrush"), "ItemBd"));
            cbiTpl.Triggers.Add(cbiHover);
            cbiTpl.Triggers.Add(cbiSel);

            cbiStyle.Setters.Add(new Setter(Control.TemplateProperty, cbiTpl));
            Resources[typeof(ComboBoxItem)] = cbiStyle;
        }

        private void ApplyThemeResources(ThemePalette p)
        {
            _palette = p;
            Resources["BgBrush"] = B(p.Bg);
            Resources["SidebarBrush"] = B(p.Sidebar);
            Resources["SurfaceBrush"] = B(p.Surface);
            Resources["SurfaceHighBrush"] = B(p.SurfaceHigh);
            Resources["BorderBrushDyn"] = B(p.Border);
            Resources["CardHoverBorderBrush"] = B(p.IsDark ? Color.FromArgb(88, 255, 255, 255) : Color.FromArgb(72, 0, 0, 0));
            Resources["TextPrimaryBrush"] = B(p.TextPrimary);
            Resources["TextSecondaryBrush"] = B(p.TextSecondary);
            Resources["TextTertiaryBrush"] = B(p.TextTertiary);
            Resources["AccentBrush"] = B(p.Accent);
            Resources["OnAccentBrush"] = B(p.OnAccent);
            Resources["AccentSoftBrush"] = B(Color.FromArgb(p.IsDark ? (byte)42 : (byte)22, p.Accent.R, p.Accent.G, p.Accent.B));
            Resources["ScrollThumbBrush"] = B(p.IsDark ? Color.FromArgb(62, 255, 255, 255) : Color.FromArgb(55, 0, 0, 0));
            Resources["DangerBrush"] = B(Color.FromRgb(239, 68, 68));
        }

        private void ApplyWindowFrameAttributes()
        {
            try
            {
                var hwnd = new WindowInteropHelper(this).Handle;
                int dark = _palette.IsDark ? 1 : 0;
                DwmSetWindowAttribute(hwnd, 20, ref dark, sizeof(int));
                int corner = 2; // DWMWCP_ROUND on Win11
                DwmSetWindowAttribute(hwnd, 33, ref corner, sizeof(int));
            }
            catch { }
        }

        private void BuildUi()
        {
            SetResourceReference(BackgroundProperty, "BgBrush");

            _rootBorder = new Border { BorderThickness = new Thickness(1) };
            _rootBorder.SetResourceReference(Border.BackgroundProperty, "BgBrush");
            _rootBorder.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");

            var rootGrid = new Grid();
            rootGrid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(60) });
            rootGrid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

            _topBar = BuildTopBar();
            Grid.SetRow(_topBar, 0);
            rootGrid.Children.Add(_topBar);

            var body = new Grid();
            body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(284) });
            body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

            _sideBar = BuildSideBar();
            Grid.SetColumn(_sideBar, 0);
            body.Children.Add(_sideBar);

            var galleryPanel = BuildGalleryPanel();
            Grid.SetColumn(galleryPanel, 1);
            body.Children.Add(galleryPanel);

            Grid.SetRow(body, 1);
            rootGrid.Children.Add(body);

            _rootBorder.Child = rootGrid;
            Content = _rootBorder;
        }

        private Grid BuildTopBar()
        {
            var bar = new Grid { Margin = new Thickness(18, 0, 10, 0) };
            bar.SetResourceReference(Panel.BackgroundProperty, "BgBrush");
            bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            bar.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            bar.MouseLeftButtonDown += (s, e) =>
            {
                if (e.OriginalSource is TextBox) return;
                if (e.ClickCount == 2) ToggleMaximize();
                else if (e.ButtonState == MouseButtonState.Pressed) try { DragMove(); } catch { }
            };

            // Brand cluster
            var brand = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            brand.Children.Add(CreateMiniLogo());
            var titleStack = new StackPanel { Margin = new Thickness(11, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            var brandTitle = new TextBlock { Text = "织影传图", FontSize = 15, FontWeight = FontWeights.Bold };
            brandTitle.SetResourceReference(TextBlock.ForegroundProperty, "TextPrimaryBrush");
            _countText = new TextBlock { Text = "正在扫描壁纸…", FontSize = 11, Margin = new Thickness(0, 1, 0, 0) };
            _countText.SetResourceReference(TextBlock.ForegroundProperty, "TextSecondaryBrush");
            titleStack.Children.Add(brandTitle);
            titleStack.Children.Add(_countText);
            brand.Children.Add(titleStack);
            Grid.SetColumn(brand, 0);
            bar.Children.Add(brand);

            // Search bar (center)
            var searchBorder = new Border
            {
                Height = 36,
                MaxWidth = 360,
                MinWidth = 180,
                CornerRadius = new CornerRadius(18),
                BorderThickness = new Thickness(1),
                Margin = new Thickness(24, 0, 18, 0),
                Padding = new Thickness(14, 0, 12, 0),
                VerticalAlignment = VerticalAlignment.Center
            };
            searchBorder.SetResourceReference(Border.BackgroundProperty, "SurfaceBrush");
            searchBorder.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");
            var searchGrid = new Grid();
            _searchPlaceholder = new TextBlock
            {
                Text = "搜索 Wallpaper Engine 网页壁纸…",
                FontSize = 12.5,
                VerticalAlignment = VerticalAlignment.Center,
                IsHitTestVisible = false
            };
            _searchPlaceholder.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            _searchBox = new TextBox
            {
                Background = Brushes.Transparent,
                BorderThickness = new Thickness(0),
                FontSize = 12.5,
                VerticalContentAlignment = VerticalAlignment.Center,
                Padding = new Thickness(0)
            };
            _searchBox.SetResourceReference(TextBox.ForegroundProperty, "TextPrimaryBrush");
            _searchBox.SetResourceReference(TextBox.CaretBrushProperty, "AccentBrush");
            _searchBox.TextChanged += (s, e) =>
            {
                _searchPlaceholder.Visibility = string.IsNullOrEmpty(_searchBox.Text) ? Visibility.Visible : Visibility.Collapsed;
                ApplyFilterAndSort();
            };
            searchGrid.Children.Add(_searchPlaceholder);
            searchGrid.Children.Add(_searchBox);
            searchBorder.Child = searchGrid;
            Grid.SetColumn(searchBorder, 1);
            bar.Children.Add(searchBorder);

            // Right actions
            var right = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };

            var filters = new[] { Tuple.Create("all", "全部"), Tuple.Create("local", "本地"), Tuple.Create("workshop", "工坊") };
            foreach (var f in filters)
            {
                var key = f.Item1;
                var btn = CreatePillButton(f.Item2, 12, new Thickness(12, 6, 12, 6));
                btn.Margin = new Thickness(0, 0, 5, 0);
                btn.Click += (s, e) => { _sourceFilter = key; ApplyFilterAndSort(); UpdateFilterStyles(); };
                _filterButtons[key] = btn;
                right.Children.Add(btn);
            }

            _sortBtn = CreatePillButton("最新 ▾", 12, new Thickness(12, 6, 12, 6));
            _sortBtn.Margin = new Thickness(4, 0, 5, 0);
            _sortBtn.SetResourceReference(Control.BackgroundProperty, "SurfaceBrush");
            _sortBtn.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            _sortBtn.SetResourceReference(Control.BorderBrushProperty, "BorderBrushDyn");
            _sortBtn.BorderThickness = new Thickness(1);
            _sortBtn.Click += (s, e) =>
            {
                _sortMode = _sortMode == "time" ? "name" : (_sortMode == "name" ? "size" : "time");
                _sortBtn.Content = _sortMode == "time" ? "最新 ▾" : (_sortMode == "name" ? "名称 ▾" : "大小 ▾");
                ApplyFilterAndSort();
            };
            right.Children.Add(_sortBtn);

            var refreshBtn = CreatePillButton("刷新", 12, new Thickness(12, 6, 12, 6));
            refreshBtn.Margin = new Thickness(0, 0, 12, 0);
            refreshBtn.SetResourceReference(Control.BackgroundProperty, "SurfaceBrush");
            refreshBtn.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            refreshBtn.SetResourceReference(Control.BorderBrushProperty, "BorderBrushDyn");
            refreshBtn.BorderThickness = new Thickness(1);
            refreshBtn.Click += (s, e) => RefreshLibrary();
            right.Children.Add(refreshBtn);

            // Theme dots matching mobile app's 4 themes
            foreach (var tp in ThemePalette.All)
            {
                var target = tp;
                var dot = new Border
                {
                    Width = 15,
                    Height = 15,
                    CornerRadius = new CornerRadius(7.5),
                    Margin = new Thickness(3, 0, 3, 0),
                    Cursor = Cursors.Hand,
                    ToolTip = tp.Name,
                    Background = B(tp.Id == "daylight" ? Color.FromRgb(242, 242, 247) : (tp.Id == "stone" ? Color.FromRgb(124, 110, 92) : (tp.Id == "crimson" ? tp.Accent : Color.FromRgb(28, 28, 32))))
                };
                dot.MouseLeftButtonDown += (s, e) =>
                {
                    e.Handled = true;
                    _cfg.ThemeId = target.Id;
                    _cfg.Save();
                    ApplyThemeResources(target);
                    UpdateThemeVisuals();
                    ApplyWindowFrameAttributes();
                };
                _themeDots[tp.Id] = dot;
                right.Children.Add(dot);
            }

            // Window caption buttons
            var winControls = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(14, 0, 0, 0) };
            winControls.Children.Add(CreateCaptionButton("─", (s, e) => WindowState = WindowState.Minimized, false));
            winControls.Children.Add(CreateCaptionButton("□", (s, e) => ToggleMaximize(), false));
            winControls.Children.Add(CreateCaptionButton("✕", (s, e) => Close(), true));
            right.Children.Add(winControls);

            Grid.SetColumn(right, 2);
            bar.Children.Add(right);
            return bar;
        }

        private void ToggleMaximize()
        {
            WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        }

        private UIElement CreateMiniLogo()
        {
            // Render the same clean vector geometry as app.ico / Android adaptive icon,
            // with an explicit rounded RectangleGeometry Clip because WPF Border.ClipToBounds
            // only clips to the rectangular bounding box (which previously let white waves leak past corners).
            _logoBox = new Border
            {
                Width = 30,
                Height = 30,
                CornerRadius = new CornerRadius(8.5)
            };

            var inner = new Canvas
            {
                Width = 30,
                Height = 30,
                Clip = new RectangleGeometry(new Rect(1, 1, 28, 28), 7.5, 7.5)
            };

            _logoWave1 = new System.Windows.Shapes.Path
            {
                Data = Geometry.Parse("M-2,18 C5,13 11,12.5 17,15.5 C23,18.5 27,16.5 32,12 L32,32 L-2,32 Z")
            };
            _logoWave2 = new System.Windows.Shapes.Path
            {
                Data = Geometry.Parse("M-2,22 C5,17.5 11.5,18 18,21 C23,23.2 27.5,21.5 32,17.5 L32,32 L-2,32 Z")
            };
            var dot = new Ellipse
            {
                Width = 5.5,
                Height = 5.5,
                Fill = B(ThemePalette.Hex("#E0343A"))
            };
            Canvas.SetLeft(dot, 19.5);
            Canvas.SetTop(dot, 6.0);

            inner.Children.Add(_logoWave1);
            inner.Children.Add(_logoWave2);
            inner.Children.Add(dot);

            _logoFrameStroke = new Border
            {
                Width = 30,
                Height = 30,
                CornerRadius = new CornerRadius(8.5),
                BorderThickness = new Thickness(1.6),
                Background = Brushes.Transparent,
                IsHitTestVisible = false
            };

            var stack = new Grid { Width = 30, Height = 30 };
            stack.Children.Add(_logoBox);
            stack.Children.Add(inner);
            stack.Children.Add(_logoFrameStroke);
            return stack;
        }

        private Border BuildSideBar()
        {
            var wrap = new Border
            {
                BorderThickness = new Thickness(0, 1, 1, 0),
                Padding = new Thickness(16, 14, 16, 16)
            };
            wrap.SetResourceReference(Border.BackgroundProperty, "SidebarBrush");
            wrap.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");

            var dock = new DockPanel { LastChildFill = true };

            // Bottom sticky send dock
            var sendDock = new StackPanel { Margin = new Thickness(0, 14, 0, 0) };
            DockPanel.SetDock(sendDock, Dock.Bottom);

            var sep = new Border { Height = 1, Margin = new Thickness(0, 0, 0, 12) };
            sep.SetResourceReference(Border.BackgroundProperty, "BorderBrushDyn");
            sendDock.Children.Add(sep);

            var selInfo = new Grid { Margin = new Thickness(2, 0, 2, 9) };
            _selectionText = new TextBlock { Text = "未选择壁纸", FontSize = 12.5, FontWeight = FontWeights.SemiBold };
            _selectionText.SetResourceReference(TextBlock.ForegroundProperty, "TextPrimaryBrush");
            _selectionSizeText = new TextBlock { Text = "", FontSize = 11.5, HorizontalAlignment = HorizontalAlignment.Right };
            _selectionSizeText.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            selInfo.Children.Add(_selectionText);
            selInfo.Children.Add(_selectionSizeText);
            sendDock.Children.Add(selInfo);

            _sendBtn = CreatePrimaryButton("发送到手机");
            _sendBtn.IsEnabled = false;
            _sendBtn.Click += (s, e) => SendSelectedAsync();
            sendDock.Children.Add(_sendBtn);

            _progressBar = CreateRoundedProgressBar();
            _progressBar.Visibility = Visibility.Collapsed;
            sendDock.Children.Add(_progressBar);

            _statusText = new TextBlock
            {
                Text = "双击卡片可直接发送到手机",
                FontSize = 11.5,
                TextWrapping = TextWrapping.Wrap,
                Margin = new Thickness(2, 8, 2, 0),
                LineHeight = 17
            };
            _statusText.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            sendDock.Children.Add(_statusText);

            dock.Children.Add(sendDock);

            // Top scrollable controls
            var stack = new StackPanel();

            // Device card
            stack.Children.Add(SectionLabel("接收手机"));
            var devCard = new StackPanel();
            var devHeader = new Grid { Margin = new Thickness(0, 0, 0, 9) };
            var statusRow = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            _connDot = new Ellipse { Width = 7, Height = 7, Fill = B(Color.FromRgb(110, 110, 120)), Margin = new Thickness(0, 0, 6, 0) };
            _connText = new TextBlock { Text = "正在扫描局域网…", FontSize = 11.5 };
            _connText.SetResourceReference(TextBlock.ForegroundProperty, "TextSecondaryBrush");
            statusRow.Children.Add(_connDot);
            statusRow.Children.Add(_connText);

            _scanBtn = CreatePillButton("扫描", 11.5, new Thickness(11, 4, 11, 4));
            _scanBtn.HorizontalAlignment = HorizontalAlignment.Right;
            _scanBtn.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");
            _scanBtn.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            _scanBtn.Click += (s, e) => ScanDevicesAsync();
            devHeader.Children.Add(statusRow);
            devHeader.Children.Add(_scanBtn);
            devCard.Children.Add(devHeader);

            _deviceCombo = CreateThemedComboBox();
            _deviceCombo.Margin = new Thickness(0, 0, 0, 8);
            _deviceCombo.SelectionChanged += (s, e) =>
            {
                if (_suppressDeviceSelection) return;
                var dev = _deviceCombo.SelectedItem as PhoneDevice;
                if (dev != null)
                {
                    _hostBox.Text = dev.Host;
                    _portBox.Text = dev.Port.ToString();
                    _cfg.Host = dev.Host;
                    _cfg.Port = dev.Port;
                    _cfg.Save();
                }
            };
            devCard.Children.Add(_deviceCombo);

            var addrGrid = new Grid();
            addrGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            addrGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(6) });
            addrGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(64) });
            var hostWrap = CreateInputBoxWithPlaceholder(_cfg.Host, "手机 IP 地址", out _hostBox, out _hostPlaceholder);
            _hostBox.LostFocus += (s, e) => { _cfg.Host = _hostBox.Text.Trim(); _cfg.Save(); };
            _portBox = CreateInputBox(_cfg.Port.ToString(), "端口");
            _portBox.HorizontalContentAlignment = HorizontalAlignment.Center;
            _portBox.LostFocus += (s, e) =>
            {
                int p;
                if (int.TryParse(_portBox.Text.Trim(), out p) && p > 0 && p < 65536) { _cfg.Port = p; _cfg.Save(); }
            };
            Grid.SetColumn(hostWrap, 0);
            Grid.SetColumn(_portBox, 2);
            addrGrid.Children.Add(hostWrap);
            addrGrid.Children.Add(_portBox);
            devCard.Children.Add(addrGrid);

            stack.Children.Add(WrapCard(devCard));

            // Pair code card
            stack.Children.Add(SectionLabel("6 位配对码"));
            var codeCard = new StackPanel();
            var codeWrap = CreateInputBoxWithPlaceholder(_cfg.PairCode, "0 0 0 0 0 0", out _codeBox, out _codePlaceholder);
            _codeBox.Height = 42;
            _codeBox.FontFamily = new FontFamily("Consolas, Cascadia Mono, monospace");
            _codeBox.FontSize = 18;
            _codeBox.FontWeight = FontWeights.Bold;
            _codeBox.HorizontalContentAlignment = HorizontalAlignment.Center;
            _codeBox.MaxLength = 6;
            _codePlaceholder.FontFamily = _codeBox.FontFamily;
            _codePlaceholder.FontSize = 15;
            _codePlaceholder.HorizontalAlignment = HorizontalAlignment.Center;
            _codePlaceholder.Margin = new Thickness(0);
            _codeBox.TextChanged += (s, e) =>
            {
                string clean = Regex.Replace(_codeBox.Text ?? "", @"\D", "");
                if (_codeBox.Text != clean)
                {
                    _codeBox.Text = clean;
                    _codeBox.CaretIndex = clean.Length;
                }
                _codePlaceholder.Visibility = string.IsNullOrEmpty(clean) ? Visibility.Visible : Visibility.Collapsed;
                _cfg.PairCode = clean;
            };
            _codeBox.LostFocus += (s, e) => _cfg.Save();
            codeCard.Children.Add(codeWrap);
            var codeHint = new TextBlock
            {
                Text = "见手机「织影壁纸 → 配对」页，自动记住",
                FontSize = 10.5,
                HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 8, 0, 0)
            };
            codeHint.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            codeCard.Children.Add(codeHint);
            stack.Children.Add(WrapCard(codeCard));

            // Duplicate policy
            stack.Children.Add(SectionLabel("同名壁纸处理"));
            var dupCard = new StackPanel();
            _replaceCombo = CreateThemedComboBox();
            _replaceCombo.Items.Add(new ComboBoxItem { Content = "发现同名时询问我", Tag = "ask" });
            _replaceCombo.Items.Add(new ComboBoxItem { Content = "默认覆盖更新（保留参数）", Tag = "overwrite" });
            _replaceCombo.Items.Add(new ComboBoxItem { Content = "始终另存为新壁纸", Tag = "copy" });
            foreach (ComboBoxItem item in _replaceCombo.Items)
            {
                if (string.Equals(item.Tag as string, _cfg.ReplaceMode, StringComparison.OrdinalIgnoreCase))
                {
                    _replaceCombo.SelectedItem = item;
                    break;
                }
            }
            if (_replaceCombo.SelectedItem == null) _replaceCombo.SelectedIndex = 0;
            _replaceCombo.SelectionChanged += (s, e) =>
            {
                var ci = _replaceCombo.SelectedItem as ComboBoxItem;
                if (ci != null) { _cfg.ReplaceMode = ci.Tag as string; _cfg.Save(); }
            };
            dupCard.Children.Add(_replaceCombo);
            stack.Children.Add(WrapCard(dupCard));

            // Drop external folder/zip card with dashed rounded border
            var dzOuter = new Grid { Margin = new Thickness(0, 14, 0, 0), Cursor = Cursors.Hand };
            _dropZone = new Border
            {
                CornerRadius = new CornerRadius(14),
                Padding = new Thickness(12, 14, 12, 14)
            };
            _dropZone.SetResourceReference(Border.BackgroundProperty, "SurfaceBrush");
            _dropDashRect = new Rectangle
            {
                RadiusX = 14,
                RadiusY = 14,
                StrokeThickness = 1.2,
                StrokeDashArray = new DoubleCollection { 4, 3 },
                IsHitTestVisible = false
            };
            _dropDashRect.SetResourceReference(Shape.StrokeProperty, "BorderBrushDyn");

            var dzStack = new StackPanel { HorizontalAlignment = HorizontalAlignment.Center };
            var dzTitle = new TextBlock
            {
                Text = "拖入任意文件夹或 ZIP",
                FontSize = 12.5,
                FontWeight = FontWeights.SemiBold,
                HorizontalAlignment = HorizontalAlignment.Center
            };
            dzTitle.SetResourceReference(TextBlock.ForegroundProperty, "TextPrimaryBrush");
            var dzHint = new TextBlock
            {
                Text = "或点击手动添加壁纸目录",
                FontSize = 11,
                HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 3, 0, 0)
            };
            dzHint.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            dzStack.Children.Add(dzTitle);
            dzStack.Children.Add(dzHint);
            _dropZone.Child = dzStack;
            dzOuter.Children.Add(_dropZone);
            dzOuter.Children.Add(_dropDashRect);
            dzOuter.MouseEnter += (s, e) => _dropDashRect.SetResourceReference(Shape.StrokeProperty, "CardHoverBorderBrush");
            dzOuter.MouseLeave += (s, e) => _dropDashRect.SetResourceReference(Shape.StrokeProperty, "BorderBrushDyn");
            dzOuter.MouseLeftButtonDown += (s, e) => PickExternalFolder();
            stack.Children.Add(dzOuter);

            // Batch select helpers
            var helperGrid = new Grid { Margin = new Thickness(0, 12, 0, 0) };
            helperGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            helperGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(8) });
            helperGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

            var selAllBtn = CreatePillButton("全选当前", 12, new Thickness(0, 7, 0, 7));
            selAllBtn.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");
            selAllBtn.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            selAllBtn.Click += (s, e) =>
            {
                foreach (var it in _visibleItems) { it.IsSelected = true; _selectedIds.Add(it.Id); }
                UpdateSelectionUi();
            };
            var clearSelBtn = CreatePillButton("清空选择", 12, new Thickness(0, 7, 0, 7));
            clearSelBtn.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");
            clearSelBtn.SetResourceReference(Control.ForegroundProperty, "TextSecondaryBrush");
            clearSelBtn.Click += (s, e) =>
            {
                foreach (var it in _allItems) it.IsSelected = false;
                _selectedIds.Clear();
                UpdateSelectionUi();
            };
            Grid.SetColumn(selAllBtn, 0);
            Grid.SetColumn(clearSelBtn, 2);
            helperGrid.Children.Add(selAllBtn);
            helperGrid.Children.Add(clearSelBtn);
            stack.Children.Add(helperGrid);

            dock.Children.Add(new ScrollViewer
            {
                Content = stack,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled
            });

            wrap.Child = dock;
            return wrap;
        }

        private UIElement BuildGalleryPanel()
        {
            var container = new Grid();
            _galleryScroll = new ScrollViewer
            {
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                Padding = new Thickness(18, 16, 4, 22)
            };

            _grid = new ItemsControl
            {
                ItemsSource = _visibleItems,
                ItemsPanel = new ItemsPanelTemplate(new FrameworkElementFactory(typeof(WrapPanel))),
                ItemTemplate = CreateCardTemplate()
            };
            _galleryScroll.Content = _grid;
            _galleryScroll.SizeChanged += (s, e) => UpdateCardWidth();
            container.Children.Add(_galleryScroll);

            _emptyText = new TextBlock
            {
                Text = "未检测到 Wallpaper Engine 网页壁纸\n请点击左侧「拖入任意文件夹或 ZIP」手动添加目录",
                FontSize = 13.5,
                TextAlignment = TextAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
                LineHeight = 22,
                Visibility = Visibility.Collapsed
            };
            _emptyText.SetResourceReference(TextBlock.ForegroundProperty, "TextSecondaryBrush");
            container.Children.Add(_emptyText);

            return container;
        }

        private DataTemplate CreateCardTemplate()
        {
            var dt = new DataTemplate(typeof(WallpaperEntry));
            var outer = new FrameworkElementFactory(typeof(Border));
            outer.Name = "CardBorder";
            outer.SetBinding(Border.WidthProperty, new Binding("CardWidth") { RelativeSource = new RelativeSource(RelativeSourceMode.FindAncestor, typeof(MainWindow), 1) });
            outer.SetValue(Border.MarginProperty, new Thickness(0, 0, 14, 14));
            outer.SetValue(Border.CornerRadiusProperty, new CornerRadius(14));
            outer.SetValue(Border.BorderThicknessProperty, new Thickness(1.5));
            outer.SetValue(Border.CursorProperty, Cursors.Hand);
            outer.SetValue(Border.ClipToBoundsProperty, true);
            outer.SetResourceReference(Border.BackgroundProperty, "SurfaceBrush");
            outer.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");
            outer.AddHandler(UIElement.MouseLeftButtonDownEvent, new MouseButtonEventHandler(OnCardClick));

            var stack = new FrameworkElementFactory(typeof(StackPanel));

            // Thumbnail box
            var imgBox = new FrameworkElementFactory(typeof(Grid));
            imgBox.SetValue(FrameworkElement.HeightProperty, 126.0);
            imgBox.SetResourceReference(Panel.BackgroundProperty, "SurfaceHighBrush");

            var imgClip = new FrameworkElementFactory(typeof(Border));
            imgClip.SetValue(Border.CornerRadiusProperty, new CornerRadius(12, 12, 0, 0));
            imgClip.SetValue(UIElement.ClipToBoundsProperty, true);

            var img = new FrameworkElementFactory(typeof(Image));
            img.SetBinding(Image.SourceProperty, new Binding("Thumbnail"));
            img.SetValue(Image.StretchProperty, Stretch.UniformToFill);
            img.SetValue(RenderOptions.BitmapScalingModeProperty, BitmapScalingMode.Linear);
            imgClip.AppendChild(img);
            imgBox.AppendChild(imgClip);

            // Source badge (top-right)
            var badge = new FrameworkElementFactory(typeof(Border));
            badge.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Right);
            badge.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Top);
            badge.SetValue(FrameworkElement.MarginProperty, new Thickness(0, 7, 7, 0));
            badge.SetValue(Border.CornerRadiusProperty, new CornerRadius(8));
            badge.SetValue(Border.PaddingProperty, new Thickness(7, 2.5, 7, 2.5));
            badge.SetValue(Border.BackgroundProperty, B(Color.FromArgb(165, 10, 10, 14)));
            var badgeTxt = new FrameworkElementFactory(typeof(TextBlock));
            badgeTxt.SetBinding(TextBlock.TextProperty, new Binding("SourceLabel"));
            badgeTxt.SetValue(TextBlock.FontSizeProperty, 10.0);
            badgeTxt.SetValue(TextBlock.ForegroundProperty, Brushes.White);
            badge.AppendChild(badgeTxt);
            imgBox.AppendChild(badge);

            // Selection check badge (top-left)
            var check = new FrameworkElementFactory(typeof(Border));
            check.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Left);
            check.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Top);
            check.SetValue(FrameworkElement.MarginProperty, new Thickness(7, 7, 0, 0));
            check.SetValue(Border.WidthProperty, 22.0);
            check.SetValue(Border.HeightProperty, 22.0);
            check.SetValue(Border.CornerRadiusProperty, new CornerRadius(11));
            check.SetResourceReference(Border.BackgroundProperty, "AccentBrush");
            check.SetBinding(UIElement.VisibilityProperty, new Binding("IsSelected")
            {
                Converter = new BooleanToVisibilityConverter()
            });
            var checkTxt = new FrameworkElementFactory(typeof(TextBlock));
            checkTxt.SetValue(TextBlock.TextProperty, "✓");
            checkTxt.SetValue(TextBlock.FontSizeProperty, 12.0);
            checkTxt.SetValue(TextBlock.FontWeightProperty, FontWeights.Bold);
            checkTxt.SetResourceReference(TextBlock.ForegroundProperty, "OnAccentBrush");
            checkTxt.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Center);
            checkTxt.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
            check.AppendChild(checkTxt);
            imgBox.AppendChild(check);

            stack.AppendChild(imgBox);

            // Text area
            var meta = new FrameworkElementFactory(typeof(StackPanel));
            meta.SetValue(FrameworkElement.MarginProperty, new Thickness(11, 9, 11, 10));

            var title = new FrameworkElementFactory(typeof(TextBlock));
            title.SetBinding(TextBlock.TextProperty, new Binding("Title"));
            title.SetValue(TextBlock.FontSizeProperty, 12.5);
            title.SetValue(TextBlock.FontWeightProperty, FontWeights.SemiBold);
            title.SetValue(TextBlock.TextTrimmingProperty, TextTrimming.CharacterEllipsis);
            title.SetResourceReference(TextBlock.ForegroundProperty, "TextPrimaryBrush");
            meta.AppendChild(title);

            var sub = new FrameworkElementFactory(typeof(TextBlock));
            sub.SetBinding(TextBlock.TextProperty, new Binding("SizeLabel"));
            sub.SetValue(TextBlock.FontSizeProperty, 11.0);
            sub.SetValue(FrameworkElement.MarginProperty, new Thickness(0, 3, 0, 0));
            sub.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            meta.AppendChild(sub);

            stack.AppendChild(meta);
            outer.AppendChild(stack);

            dt.VisualTree = outer;

            var hoverTrigger = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            hoverTrigger.Setters.Add(new Setter(Border.BorderBrushProperty, new DynamicResourceExtension("CardHoverBorderBrush"), "CardBorder"));
            dt.Triggers.Add(hoverTrigger);

            var selectedTrigger = new DataTrigger { Binding = new Binding("IsSelected"), Value = true };
            selectedTrigger.Setters.Add(new Setter(Border.BorderBrushProperty, new DynamicResourceExtension("AccentBrush"), "CardBorder"));
            dt.Triggers.Add(selectedTrigger);

            return dt;
        }

        private void OnCardClick(object sender, MouseButtonEventArgs e)
        {
            var el = sender as FrameworkElement;
            var entry = el != null ? el.DataContext as WallpaperEntry : null;
            if (entry == null) return;

            bool ctrl = (Keyboard.Modifiers & ModifierKeys.Control) != 0;
            if (e.ClickCount >= 2)
            {
                foreach (var it in _allItems) it.IsSelected = false;
                _selectedIds.Clear();
                entry.IsSelected = true;
                _selectedIds.Add(entry.Id);
                UpdateSelectionUi();
                SendSelectedAsync();
                return;
            }

            if (ctrl)
            {
                entry.IsSelected = !entry.IsSelected;
                if (entry.IsSelected) _selectedIds.Add(entry.Id);
                else _selectedIds.Remove(entry.Id);
            }
            else
            {
                bool wasOnlySelected = entry.IsSelected && _selectedIds.Count == 1;
                foreach (var it in _allItems) it.IsSelected = false;
                _selectedIds.Clear();
                if (!wasOnlySelected)
                {
                    entry.IsSelected = true;
                    _selectedIds.Add(entry.Id);
                }
            }
            UpdateSelectionUi();
        }

        private void UpdateSelectionUi()
        {
            var selected = _allItems.Where(x => x.IsSelected).ToList();
            if (selected.Count == 0)
            {
                _selectionText.Text = "未选择壁纸";
                _selectionSizeText.Text = "";
                _sendBtn.Content = "发送到手机";
                _sendBtn.IsEnabled = false;
            }
            else
            {
                long bytes = selected.Sum(x => x.SizeBytes);
                _selectionText.Text = string.Format("已选 {0} 张", selected.Count);
                _selectionSizeText.Text = WallpaperEntry.FormatSize(bytes);
                _sendBtn.Content = selected.Count == 1 ? "发送到手机" : string.Format("批量发送（{0}）", selected.Count);
                _sendBtn.IsEnabled = !_busy;
            }
        }

        private void RefreshLibrary()
        {
            _countText.Text = "正在扫描壁纸…";
            Task.Run(() => WeScanner.ScanAll(_cfg.CustomWeDir)).ContinueWith(t =>
            {
                Dispatcher.Invoke(() =>
                {
                    _allItems.Clear();
                    _selectedIds.Clear();
                    if (t.Status == TaskStatus.RanToCompletion && t.Result != null)
                    {
                        _allItems.AddRange(t.Result);
                    }
                    _countText.Text = string.Format("已发现 {0} 张网页壁纸", _allItems.Count);
                    ApplyFilterAndSort();
                    UpdateSelectionUi();
                    LoadThumbnailsAsync(_allItems.ToList());
                });
            });
        }

        private void ApplyFilterAndSort()
        {
            string q = (_searchBox.Text ?? "").Trim().ToLowerInvariant();
            IEnumerable<WallpaperEntry> query = _allItems;
            if (_sourceFilter != "all")
                query = query.Where(x => x.Source == _sourceFilter);
            if (!string.IsNullOrEmpty(q))
                query = query.Where(x => (x.Title ?? "").ToLowerInvariant().Contains(q));

            if (_sortMode == "name") query = query.OrderBy(x => x.Title, StringComparer.CurrentCultureIgnoreCase);
            else if (_sortMode == "size") query = query.OrderByDescending(x => x.SizeBytes);
            else query = query.OrderByDescending(x => x.ModifiedAt);

            _visibleItems.Clear();
            foreach (var it in query) _visibleItems.Add(it);
            _emptyText.Visibility = _visibleItems.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        private void LoadThumbnailsAsync(List<WallpaperEntry> snapshot)
        {
            Task.Run(() =>
            {
                foreach (var item in snapshot)
                {
                    if (item.Thumbnail != null || string.IsNullOrEmpty(item.PreviewPath)) continue;
                    try
                    {
                        var bmp = new BitmapImage();
                        bmp.BeginInit();
                        bmp.CacheOption = BitmapCacheOption.OnLoad;
                        bmp.DecodePixelWidth = 360;
                        bmp.UriSource = new Uri(item.PreviewPath, UriKind.Absolute);
                        bmp.EndInit();
                        bmp.Freeze();
                        var target = item;
                        Dispatcher.BeginInvoke(new Action(() => target.Thumbnail = bmp),
                            System.Windows.Threading.DispatcherPriority.Background);
                    }
                    catch { }
                }
            });
        }

        private void ScanDevicesAsync()
        {
            _scanBtn.IsEnabled = false;
            _connText.Text = "正在扫描局域网…";
            _connDot.Fill = B(Color.FromRgb(234, 179, 8));

            Task.Run(() => LanPusher.DiscoverDevices(1500)).ContinueWith(t =>
            {
                Dispatcher.Invoke(() =>
                {
                    _scanBtn.IsEnabled = true;
                    _devices.Clear();
                    _suppressDeviceSelection = true;
                    _deviceCombo.Items.Clear();
                    if (t.Status == TaskStatus.RanToCompletion && t.Result != null && t.Result.Count > 0)
                    {
                        _devices.AddRange(t.Result);
                        foreach (var d in _devices) _deviceCombo.Items.Add(d);
                        var chosen = _devices.FirstOrDefault(x => x.Host == _cfg.Host) ?? _devices[0];
                        _deviceCombo.SelectedItem = chosen;
                        _hostBox.Text = chosen.Host;
                        _portBox.Text = chosen.Port.ToString();
                        _cfg.Host = chosen.Host;
                        _cfg.Port = chosen.Port;
                        _cfg.Save();
                        _connDot.Fill = B(Color.FromRgb(52, 211, 153));
                        _connText.Text = string.Format("已发现 {0} 台手机", _devices.Count);
                    }
                    else
                    {
                        _connDot.Fill = B(Color.FromRgb(110, 110, 120));
                        _connText.Text = string.IsNullOrEmpty(_cfg.Host) ? "未发现手机（可手动输入 IP）" : "沿用上次 IP（点扫描重试）";
                    }
                    _suppressDeviceSelection = false;
                });
            });
        }

        private void UpdateDropZoneHighlight(bool active)
        {
            if (active) _dropDashRect.SetResourceReference(Shape.StrokeProperty, "AccentBrush");
            else _dropDashRect.SetResourceReference(Shape.StrokeProperty, "BorderBrushDyn");
        }

        private void OnWindowDragOver(object sender, DragEventArgs e)
        {
            if (e.Data.GetDataPresent(DataFormats.FileDrop))
            {
                e.Effects = DragDropEffects.Copy;
                UpdateDropZoneHighlight(true);
            }
            else e.Effects = DragDropEffects.None;
            e.Handled = true;
        }

        private void OnWindowDrop(object sender, DragEventArgs e)
        {
            UpdateDropZoneHighlight(false);
            if (!e.Data.GetDataPresent(DataFormats.FileDrop)) return;
            var paths = e.Data.GetData(DataFormats.FileDrop) as string[];
            if (paths == null || paths.Length == 0) return;

            var first = paths[0];
            if (File.Exists(first) && first.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))
            {
                SendExternalZipAsync(first);
                return;
            }
            if (Directory.Exists(first))
            {
                var entry = WeScanner.InspectSingleFolder(first);
                if (entry == null)
                {
                    SetStatus("该文件夹未包含 index.html 或 web 类型 project.json", true);
                    return;
                }
                SendEntriesAsync(new List<WallpaperEntry> { entry });
            }
        }

        private void PickExternalFolder()
        {
            using (var dlg = new System.Windows.Forms.FolderBrowserDialog())
            {
                dlg.Description = "选择 Wallpaper Engine 网页壁纸文件夹（或包含多个壁纸的目录）";
                if (dlg.ShowDialog() != System.Windows.Forms.DialogResult.OK) return;
                string picked = dlg.SelectedPath;
                var single = WeScanner.InspectSingleFolder(picked);
                if (single != null)
                {
                    SendEntriesAsync(new List<WallpaperEntry> { single });
                }
                else
                {
                    _cfg.CustomWeDir = picked;
                    _cfg.Save();
                    RefreshLibrary();
                }
            }
        }

        private void SendSelectedAsync()
        {
            var selected = _allItems.Where(x => x.IsSelected).ToList();
            if (selected.Count == 0) return;
            SendEntriesAsync(selected);
        }

        private bool ValidateTarget(out string host, out int port, out string code)
        {
            host = (_hostBox.Text ?? "").Trim();
            port = 38470;
            int.TryParse((_portBox.Text ?? "").Trim(), out port);
            if (port <= 0 || port >= 65536) port = 38470;
            code = Regex.Replace(_codeBox.Text ?? "", @"\D", "");

            if (string.IsNullOrEmpty(host))
            {
                SetStatus("请先扫描发现手机或输入手机局域网 IP", true);
                return false;
            }
            if (code.Length != 6)
            {
                SetStatus("请输入手机「配对」页显示的 6 位配对码", true);
                return false;
            }
            _cfg.Host = host;
            _cfg.Port = port;
            _cfg.PairCode = code;
            _cfg.Save();
            return true;
        }

        private async void SendExternalZipAsync(string zipPath)
        {
            string host, code;
            int port;
            if (!ValidateTarget(out host, out port, out code)) return;

            string title = System.IO.Path.GetFileNameWithoutExtension(zipPath);
            bool replace = ResolveDuplicatePolicy(host, port, title);
            if (_cancelledDuplicate) return;

            SetBusy(true);
            _progressBar.Visibility = Visibility.Visible;
            _progressBar.Value = 0;
            SetStatus("正在上传 " + title + "…", false);
            var res = await Task.Run(() => LanPusher.UploadZip(zipPath, title, host, port, code, replace, pct =>
                Dispatcher.BeginInvoke(new Action(() => _progressBar.Value = pct))));
            SetBusy(false);
            if (res.Ok)
            {
                _progressBar.Value = 100;
                SetStatus((res.Replaced ? "已覆盖更新「" : "已发送「") + res.Title + "」", false);
            }
            else
            {
                _progressBar.Visibility = Visibility.Collapsed;
                SetStatus("发送失败：" + res.Error, true);
            }
        }

        private bool ResolveDuplicatePolicy(string host, int port, string title)
        {
            _cancelledDuplicate = false;
            if (_cfg.ReplaceMode == "overwrite") return true;
            if (_cfg.ReplaceMode == "copy") return false;

            string existingTitle;
            if (!LanPusher.CheckTitleExists(host, port, title, out existingTitle)) return false;

            var r = MessageBox.Show(
                this,
                string.Format("手机壁纸库中已存在同名壁纸「{0}」。\n\n选择「是」覆盖更新（保留已调参数）；\n选择「否」另存为新壁纸；\n选择「取消」跳过此壁纸。", existingTitle),
                "发现同名壁纸",
                MessageBoxButton.YesNoCancel,
                MessageBoxImage.Question);
            if (r == MessageBoxResult.Cancel) { _cancelledDuplicate = true; return false; }
            return r == MessageBoxResult.Yes;
        }

        private async void SendEntriesAsync(List<WallpaperEntry> list)
        {
            if (_busy || list.Count == 0) return;
            string host, code;
            int port;
            if (!ValidateTarget(out host, out port, out code)) return;

            SetBusy(true);
            _progressBar.Visibility = Visibility.Visible;
            int okCount = 0;
            string lastErr = null;

            for (int i = 0; i < list.Count; i++)
            {
                var entry = list[i];
                bool replace = ResolveDuplicatePolicy(host, port, entry.Title);
                if (_cancelledDuplicate) continue;

                string prefix = list.Count > 1 ? string.Format("[{0}/{1}] ", i + 1, list.Count) : "";
                _progressBar.Value = 0;
                SetStatus(prefix + "正在打包「" + entry.Title + "」…", false);

                string tmpZip = null;
                try
                {
                    tmpZip = await Task.Run(() => LanPusher.PackFolderToTempZip(entry.FolderPath, (d, total) =>
                        Dispatcher.BeginInvoke(new Action(() => _progressBar.Value = (d * 30.0) / Math.Max(1, total)))));

                    SetStatus(prefix + "正在上传「" + entry.Title + "」…", false);
                    var res = await Task.Run(() => LanPusher.UploadZip(tmpZip, entry.Title, host, port, code, replace, pct =>
                        Dispatcher.BeginInvoke(new Action(() => _progressBar.Value = 30.0 + pct * 0.70))));
                    if (res.Ok) okCount++;
                    else lastErr = res.Error;
                }
                catch (Exception ex)
                {
                    lastErr = ex.Message;
                }
                finally
                {
                    if (!string.IsNullOrEmpty(tmpZip))
                    {
                        try { File.Delete(tmpZip); } catch { }
                    }
                }
            }

            SetBusy(false);
            if (okCount > 0 && lastErr == null)
            {
                _progressBar.Value = 100;
                SetStatus(string.Format("已成功发送 {0} 张壁纸到手机（临时文件已清理）", okCount), false);
            }
            else if (okCount > 0)
            {
                SetStatus(string.Format("已发送 {0} 张，部分失败：{1}", okCount, lastErr), true);
            }
            else if (lastErr != null)
            {
                _progressBar.Visibility = Visibility.Collapsed;
                SetStatus("发送失败：" + lastErr, true);
            }
            else
            {
                _progressBar.Visibility = Visibility.Collapsed;
                SetStatus("已取消发送", false);
            }
        }

        private void SetBusy(bool busy)
        {
            _busy = busy;
            _sendBtn.IsEnabled = !busy && _selectedIds.Count > 0;
            _scanBtn.IsEnabled = !busy;
        }

        private void SetStatus(string msg, bool isError)
        {
            _statusText.Text = msg;
            _statusText.SetResourceReference(TextBlock.ForegroundProperty, isError ? "DangerBrush" : "TextSecondaryBrush");
        }

        // ---- Control builders ----

        private TextBlock SectionLabel(string text)
        {
            var tb = new TextBlock
            {
                Text = text,
                FontSize = 11.5,
                FontWeight = FontWeights.SemiBold,
                Margin = new Thickness(4, 13, 0, 6)
            };
            tb.SetResourceReference(TextBlock.ForegroundProperty, "TextSecondaryBrush");
            return tb;
        }

        private Border WrapCard(UIElement child)
        {
            var bd = new Border
            {
                CornerRadius = new CornerRadius(14),
                BorderThickness = new Thickness(1),
                Padding = new Thickness(11, 10, 11, 10),
                Child = child
            };
            bd.SetResourceReference(Border.BackgroundProperty, "SurfaceBrush");
            bd.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");
            return bd;
        }

        private TextBox CreateInputBox(string text, string placeholder)
        {
            var tb = new TextBox
            {
                Text = text ?? "",
                Height = 32,
                FontSize = 12,
                Padding = new Thickness(9, 0, 9, 0),
                VerticalContentAlignment = VerticalAlignment.Center,
                BorderThickness = new Thickness(1),
                ToolTip = placeholder
            };
            ApplyTextBoxTemplate(tb);
            return tb;
        }

        private Grid CreateInputBoxWithPlaceholder(string text, string placeholder, out TextBox box, out TextBlock ph)
        {
            var grid = new Grid();
            box = CreateInputBox(text, placeholder);
            ph = new TextBlock
            {
                Text = placeholder,
                FontSize = 12,
                Margin = new Thickness(10, 0, 10, 0),
                VerticalAlignment = VerticalAlignment.Center,
                IsHitTestVisible = false,
                Visibility = string.IsNullOrEmpty(text) ? Visibility.Visible : Visibility.Collapsed
            };
            ph.SetResourceReference(TextBlock.ForegroundProperty, "TextTertiaryBrush");
            var phRef = ph;
            var boxRef = box;
            box.TextChanged += (s, e) =>
            {
                phRef.Visibility = string.IsNullOrEmpty(boxRef.Text) ? Visibility.Visible : Visibility.Collapsed;
            };
            grid.Children.Add(box);
            grid.Children.Add(ph);
            return grid;
        }

        private void ApplyTextBoxTemplate(TextBox tb)
        {
            tb.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");
            tb.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            tb.SetResourceReference(Control.BorderBrushProperty, "BorderBrushDyn");
            tb.SetResourceReference(TextBox.CaretBrushProperty, "AccentBrush");

            var tpl = new ControlTemplate(typeof(TextBox));
            var bd = new FrameworkElementFactory(typeof(Border));
            bd.Name = "tbBorder";
            bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(9));
            bd.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.BorderBrushProperty, new Binding("BorderBrush") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.BorderThicknessProperty, new Binding("BorderThickness") { RelativeSource = RelativeSource.TemplatedParent });

            var scroll = new FrameworkElementFactory(typeof(ScrollViewer));
            scroll.Name = "PART_ContentHost";
            scroll.SetValue(FrameworkElement.MarginProperty, new Thickness(0));
            bd.AppendChild(scroll);
            tpl.VisualTree = bd;

            var focus = new Trigger { Property = UIElement.IsKeyboardFocusedProperty, Value = true };
            focus.Setters.Add(new Setter(Border.BorderBrushProperty, new DynamicResourceExtension("CardHoverBorderBrush"), "tbBorder"));
            tpl.Triggers.Add(focus);

            tb.Template = tpl;
        }

        private ComboBox CreateThemedComboBox()
        {
            var cb = new ComboBox { Height = 34, FontSize = 12, Cursor = Cursors.Hand };
            cb.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");
            cb.SetResourceReference(Control.ForegroundProperty, "TextPrimaryBrush");
            cb.SetResourceReference(Control.BorderBrushProperty, "BorderBrushDyn");

            // ToggleButton template
            var toggleTpl = new ControlTemplate(typeof(ToggleButton));
            var tBd = new FrameworkElementFactory(typeof(Border));
            tBd.Name = "cbBd";
            tBd.SetValue(Border.CornerRadiusProperty, new CornerRadius(9));
            tBd.SetValue(Border.BorderThicknessProperty, new Thickness(1));
            tBd.SetResourceReference(Border.BackgroundProperty, "SurfaceHighBrush");
            tBd.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");

            var tGrid = new FrameworkElementFactory(typeof(Grid));
            var c1 = new FrameworkElementFactory(typeof(ColumnDefinition));
            c1.SetValue(ColumnDefinition.WidthProperty, new GridLength(1, GridUnitType.Star));
            var c2 = new FrameworkElementFactory(typeof(ColumnDefinition));
            c2.SetValue(ColumnDefinition.WidthProperty, new GridLength(24));
            tGrid.AppendChild(c1);
            tGrid.AppendChild(c2);

            var arrow = new FrameworkElementFactory(typeof(TextBlock));
            arrow.SetValue(Grid.ColumnProperty, 1);
            arrow.SetValue(TextBlock.TextProperty, "▾");
            arrow.SetValue(TextBlock.FontSizeProperty, 11.0);
            arrow.SetResourceReference(TextBlock.ForegroundProperty, "TextSecondaryBrush");
            arrow.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Center);
            arrow.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
            tGrid.AppendChild(arrow);
            tBd.AppendChild(tGrid);
            toggleTpl.VisualTree = tBd;

            var tHover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            tHover.Setters.Add(new Setter(Border.BorderBrushProperty, new DynamicResourceExtension("CardHoverBorderBrush"), "cbBd"));
            toggleTpl.Triggers.Add(tHover);

            // ComboBox template
            var tpl = new ControlTemplate(typeof(ComboBox));
            var root = new FrameworkElementFactory(typeof(Grid));

            var toggle = new FrameworkElementFactory(typeof(ToggleButton));
            toggle.Name = "ToggleButton";
            toggle.SetValue(Control.TemplateProperty, toggleTpl);
            toggle.SetValue(UIElement.FocusableProperty, false);
            toggle.SetBinding(ToggleButton.IsCheckedProperty, new Binding("IsDropDownOpen")
            {
                Mode = BindingMode.TwoWay,
                RelativeSource = RelativeSource.TemplatedParent
            });
            toggle.SetValue(ToggleButton.ClickModeProperty, ClickMode.Press);
            root.AppendChild(toggle);

            var cp = new FrameworkElementFactory(typeof(ContentPresenter));
            cp.Name = "ContentSite";
            cp.SetValue(UIElement.IsHitTestVisibleProperty, false);
            cp.SetValue(FrameworkElement.MarginProperty, new Thickness(10, 0, 26, 0));
            cp.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
            cp.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Left);
            cp.SetBinding(ContentPresenter.ContentProperty, new Binding("SelectionBoxItem") { RelativeSource = RelativeSource.TemplatedParent });
            cp.SetBinding(ContentPresenter.ContentTemplateProperty, new Binding("SelectionBoxItemTemplate") { RelativeSource = RelativeSource.TemplatedParent });
            root.AppendChild(cp);

            var popup = new FrameworkElementFactory(typeof(Popup));
            popup.Name = "Popup";
            popup.SetValue(Popup.PlacementProperty, PlacementMode.Bottom);
            popup.SetValue(Popup.AllowsTransparencyProperty, true);
            popup.SetValue(UIElement.FocusableProperty, false);
            popup.SetValue(Popup.PopupAnimationProperty, PopupAnimation.Slide);
            popup.SetBinding(Popup.IsOpenProperty, new Binding("IsDropDownOpen") { RelativeSource = RelativeSource.TemplatedParent });

            var dropBd = new FrameworkElementFactory(typeof(Border));
            dropBd.SetValue(Border.CornerRadiusProperty, new CornerRadius(10));
            dropBd.SetValue(Border.BorderThicknessProperty, new Thickness(1));
            dropBd.SetValue(FrameworkElement.MarginProperty, new Thickness(0, 4, 0, 0));
            dropBd.SetValue(Border.PaddingProperty, new Thickness(0, 3, 0, 3));
            dropBd.SetResourceReference(Border.BackgroundProperty, "SurfaceBrush");
            dropBd.SetResourceReference(Border.BorderBrushProperty, "BorderBrushDyn");
            dropBd.SetBinding(FrameworkElement.MinWidthProperty, new Binding("ActualWidth") { RelativeSource = RelativeSource.TemplatedParent });

            var sv = new FrameworkElementFactory(typeof(ScrollViewer));
            sv.SetValue(FrameworkElement.MaxHeightProperty, 220.0);
            sv.SetValue(ScrollViewer.VerticalScrollBarVisibilityProperty, ScrollBarVisibility.Auto);
            var host = new FrameworkElementFactory(typeof(StackPanel));
            host.SetValue(Panel.IsItemsHostProperty, true);
            sv.AppendChild(host);
            dropBd.AppendChild(sv);
            popup.AppendChild(dropBd);
            root.AppendChild(popup);

            tpl.VisualTree = root;
            cb.Template = tpl;
            return cb;
        }

        private ProgressBar CreateRoundedProgressBar()
        {
            var pb = new ProgressBar
            {
                Height = 5,
                Margin = new Thickness(0, 10, 0, 0),
                Minimum = 0,
                Maximum = 100,
                Value = 0,
                BorderThickness = new Thickness(0)
            };
            pb.SetResourceReference(Control.ForegroundProperty, "AccentBrush");
            pb.SetResourceReference(Control.BackgroundProperty, "SurfaceHighBrush");

            var tpl = new ControlTemplate(typeof(ProgressBar));
            var track = new FrameworkElementFactory(typeof(Border));
            track.Name = "PART_Track";
            track.SetValue(Border.CornerRadiusProperty, new CornerRadius(2.5));
            track.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });

            var ind = new FrameworkElementFactory(typeof(Border));
            ind.Name = "PART_Indicator";
            ind.SetValue(Border.CornerRadiusProperty, new CornerRadius(2.5));
            ind.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Left);
            ind.SetBinding(Border.BackgroundProperty, new Binding("Foreground") { RelativeSource = RelativeSource.TemplatedParent });
            track.AppendChild(ind);
            tpl.VisualTree = track;
            pb.Template = tpl;
            return pb;
        }

        private Button CreatePillButton(string text, double fontSize, Thickness padding)
        {
            var btn = new Button
            {
                Content = text,
                FontSize = fontSize,
                Padding = padding,
                Cursor = Cursors.Hand,
                BorderThickness = new Thickness(0)
            };
            var tpl = new ControlTemplate(typeof(Button));
            var bd = new FrameworkElementFactory(typeof(Border));
            bd.Name = "bd";
            bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(15));
            bd.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.BorderBrushProperty, new Binding("BorderBrush") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.BorderThicknessProperty, new Binding("BorderThickness") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.PaddingProperty, new Binding("Padding") { RelativeSource = RelativeSource.TemplatedParent });
            var cp = new FrameworkElementFactory(typeof(ContentPresenter));
            cp.SetValue(HorizontalAlignmentProperty, HorizontalAlignment.Center);
            cp.SetValue(VerticalAlignmentProperty, VerticalAlignment.Center);
            bd.AppendChild(cp);
            tpl.VisualTree = bd;

            var hover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            hover.Setters.Add(new Setter(UIElement.OpacityProperty, 0.88));
            var press = new Trigger { Property = ButtonBase.IsPressedProperty, Value = true };
            press.Setters.Add(new Setter(UIElement.OpacityProperty, 0.72));
            var disabled = new Trigger { Property = UIElement.IsEnabledProperty, Value = false };
            disabled.Setters.Add(new Setter(UIElement.OpacityProperty, 0.45));
            tpl.Triggers.Add(hover);
            tpl.Triggers.Add(press);
            tpl.Triggers.Add(disabled);

            btn.Template = tpl;
            return btn;
        }

        public static readonly DependencyProperty CardWidthProperty =
            DependencyProperty.Register("CardWidth", typeof(double), typeof(MainWindow), new PropertyMetadata(204.0));

        public double CardWidth
        {
            get { return (double)GetValue(CardWidthProperty); }
            set { SetValue(CardWidthProperty, value); }
        }

        private void UpdateCardWidth()
        {
            if (_galleryScroll == null) return;
            double avail = _galleryScroll.ViewportWidth;
            if (avail <= 20) avail = _galleryScroll.ActualWidth - 30;
            else avail -= 22;
            if (avail <= 200) return;

            const double gap = 14.0;
            int cols = Math.Max(2, (int)Math.Round(avail / 214.0));
            double w = Math.Floor((avail - (cols - 1) * gap) / cols);
            if (w < 160) w = 160;
            if (Math.Abs(CardWidth - w) > 0.5) CardWidth = w;
        }

        private Button CreatePrimaryButton(string text)
        {
            var btn = new Button
            {
                Content = text,
                FontSize = 13.5,
                FontWeight = FontWeights.SemiBold,
                Padding = new Thickness(0, 12, 0, 12),
                Cursor = Cursors.Hand,
                BorderThickness = new Thickness(0)
            };

            var style = new Style(typeof(Button));
            style.Setters.Add(new Setter(Control.BackgroundProperty, new DynamicResourceExtension("AccentBrush")));
            style.Setters.Add(new Setter(Control.ForegroundProperty, new DynamicResourceExtension("OnAccentBrush")));
            var disStyleTrigger = new Trigger { Property = UIElement.IsEnabledProperty, Value = false };
            disStyleTrigger.Setters.Add(new Setter(Control.BackgroundProperty, new DynamicResourceExtension("SurfaceHighBrush")));
            disStyleTrigger.Setters.Add(new Setter(Control.ForegroundProperty, new DynamicResourceExtension("TextTertiaryBrush")));
            style.Triggers.Add(disStyleTrigger);
            btn.Style = style;

            var tpl = new ControlTemplate(typeof(Button));
            var bd = new FrameworkElementFactory(typeof(Border));
            bd.Name = "bd";
            bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(14));
            bd.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });
            bd.SetBinding(Border.PaddingProperty, new Binding("Padding") { RelativeSource = RelativeSource.TemplatedParent });
            var cp = new FrameworkElementFactory(typeof(ContentPresenter));
            cp.SetValue(HorizontalAlignmentProperty, HorizontalAlignment.Center);
            cp.SetValue(VerticalAlignmentProperty, VerticalAlignment.Center);
            bd.AppendChild(cp);
            tpl.VisualTree = bd;

            var hover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            hover.Setters.Add(new Setter(UIElement.OpacityProperty, 0.90));
            var press = new Trigger { Property = ButtonBase.IsPressedProperty, Value = true };
            press.Setters.Add(new Setter(UIElement.OpacityProperty, 0.76));
            tpl.Triggers.Add(hover);
            tpl.Triggers.Add(press);

            btn.Template = tpl;
            return btn;
        }

        private Button CreateCaptionButton(string symbol, RoutedEventHandler onClick, bool isClose)
        {
            var btn = new Button
            {
                Content = symbol,
                Width = 34,
                Height = 28,
                FontSize = 11,
                Background = Brushes.Transparent,
                BorderThickness = new Thickness(0),
                Cursor = Cursors.Hand
            };
            btn.SetResourceReference(Control.ForegroundProperty, "TextSecondaryBrush");

            var tpl = new ControlTemplate(typeof(Button));
            var bd = new FrameworkElementFactory(typeof(Border));
            bd.Name = "capBd";
            bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(7));
            bd.SetValue(Border.BackgroundProperty, Brushes.Transparent);
            var cp = new FrameworkElementFactory(typeof(ContentPresenter));
            cp.SetValue(HorizontalAlignmentProperty, HorizontalAlignment.Center);
            cp.SetValue(VerticalAlignmentProperty, VerticalAlignment.Center);
            bd.AppendChild(cp);
            tpl.VisualTree = bd;

            var hover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            if (isClose)
            {
                hover.Setters.Add(new Setter(Border.BackgroundProperty, B(Color.FromRgb(224, 52, 58)), "capBd"));
                hover.Setters.Add(new Setter(Control.ForegroundProperty, Brushes.White));
            }
            else
            {
                hover.Setters.Add(new Setter(Border.BackgroundProperty, new DynamicResourceExtension("SurfaceHighBrush"), "capBd"));
                hover.Setters.Add(new Setter(Control.ForegroundProperty, new DynamicResourceExtension("TextPrimaryBrush")));
            }
            tpl.Triggers.Add(hover);
            btn.Template = tpl;
            btn.Click += onClick;
            return btn;
        }

        private void UpdateThemeVisuals()
        {
            if (_logoBox != null)
            {
                bool light = !_palette.IsDark;
                _logoBox.Background = B(light ? ThemePalette.Hex("#F5F5F7") : ThemePalette.Hex("#111115"));
                if (_logoFrameStroke != null)
                    _logoFrameStroke.BorderBrush = B(light ? ThemePalette.Hex("#141417") : ThemePalette.Hex("#F5F5F7"));
                _logoWave1.Fill = B(light ? Color.FromArgb(65, 20, 20, 23) : Color.FromArgb(65, 255, 255, 255));
                _logoWave2.Fill = B(light ? Color.FromArgb(240, 20, 20, 23) : Color.FromArgb(240, 245, 245, 247));
            }

            foreach (var kv in _themeDots)
            {
                bool active = kv.Key == _palette.Id;
                kv.Value.BorderBrush = active ? B(_palette.Accent) : B(_palette.Border);
                kv.Value.BorderThickness = new Thickness(active ? 2 : 1);
            }
            UpdateFilterStyles();
        }

        private void UpdateFilterStyles()
        {
            foreach (var kv in _filterButtons)
            {
                bool active = kv.Key == _sourceFilter;
                kv.Value.SetResourceReference(Control.BackgroundProperty, active ? "AccentBrush" : "SurfaceBrush");
                kv.Value.SetResourceReference(Control.ForegroundProperty, active ? "OnAccentBrush" : "TextSecondaryBrush");
                kv.Value.SetResourceReference(Control.BorderBrushProperty, active ? "AccentBrush" : "BorderBrushDyn");
                kv.Value.BorderThickness = new Thickness(active ? 0 : 1);
            }
        }
    }
}
