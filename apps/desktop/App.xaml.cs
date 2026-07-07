using Windows.ApplicationModel;
using Windows.ApplicationModel.Activation;
using Windows.Foundation;
using Windows.Foundation.Collections;
using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Data;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Navigation;
using Microsoft.UI.Xaml.Shapes;

// To learn more about WinUI, the WinUI project structure,
// and more about our project templates, see: http://aka.ms/winui-project-info.

namespace Audixa.Desktop;

/// <summary>
/// Provides application-specific behavior to supplement the default Application class.
/// </summary>
public partial class App : Application
{
    private Window? _window;
    public static Window? MainWindow { get; private set; }
    
    /// <summary>
    /// Initializes the singleton application object.  This is the first line of authored code
    /// executed, and as such is the logical equivalent of main() or WinMain().
    /// </summary>
    public App()
    {
        AppLog.Initialize();
        AppLog.Info("App constructing");
        UnhandledException += App_UnhandledException;
        AppDomain.CurrentDomain.UnhandledException += CurrentDomain_UnhandledException;
        TaskScheduler.UnobservedTaskException += TaskScheduler_UnobservedTaskException;
        AppDomain.CurrentDomain.ProcessExit += CurrentDomain_ProcessExit;
        InitializeComponent();
        AppLog.Info("App constructed");
    }

    /// <summary>
    /// Invoked when the application is launched.
    /// </summary>
    /// <param name="args">Details about the launch request and process.</param>
    protected override void OnLaunched(Microsoft.UI.Xaml.LaunchActivatedEventArgs args)
    {
        AppLog.Info("App launch started", new Dictionary<string, object?>
        {
            ["arguments"] = args.Arguments
        });
        _window = new MainWindow();
        MainWindow = _window;
        _window.Activate();
        AppLog.Info("App launch completed");
    }

    private static void App_UnhandledException(object sender, Microsoft.UI.Xaml.UnhandledExceptionEventArgs e)
    {
        AppLog.Fatal("Application unhandled exception", e.Exception, new Dictionary<string, object?>
        {
            ["handled"] = e.Handled,
            ["message"] = e.Message
        });
    }

    private static void CurrentDomain_UnhandledException(object sender, System.UnhandledExceptionEventArgs e)
    {
        AppLog.Fatal("AppDomain unhandled exception", e.ExceptionObject as Exception, new Dictionary<string, object?>
        {
            ["isTerminating"] = e.IsTerminating,
            ["exceptionObject"] = e.ExceptionObject?.ToString()
        });
    }

    private static void TaskScheduler_UnobservedTaskException(object? sender, UnobservedTaskExceptionEventArgs e)
    {
        AppLog.Error("TaskScheduler unobserved task exception", e.Exception, new Dictionary<string, object?>
        {
            ["observed"] = e.Observed
        });
    }

    private static void CurrentDomain_ProcessExit(object? sender, EventArgs e)
    {
        AppLog.Info("Process exiting");
    }
}
