using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;

// To learn more about WinUI, the WinUI project structure,
// and more about our project templates, see: http://aka.ms/winui-project-info.

namespace Audixa.Desktop;

/// <summary>
/// The application window. This hosts a Frame that displays pages. Add your
/// UI and logic to MainPage.xaml / MainPage.xaml.cs instead of here so you
/// can use Page features such as navigation events and the Loaded lifecycle.
/// </summary>
public sealed partial class MainWindow : Window
{
    public MainWindow()
    {
        AppLog.Info("MainWindow constructing");
        InitializeComponent();
        AppLog.Info("MainWindow XAML initialized");

        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        AppLog.Info("MainWindow title bar configured");

        AppWindow.SetIcon("Assets/AppIcon.ico");
        AppLog.Info("MainWindow icon configured");

        // Navigate the root frame to the main page on startup.
        var navigated = RootFrame.Navigate(typeof(MainPage));
        AppLog.Info("MainWindow root frame navigation completed", new Dictionary<string, object?>
        {
            ["targetPage"] = nameof(MainPage),
            ["navigated"] = navigated
        });
    }
}
