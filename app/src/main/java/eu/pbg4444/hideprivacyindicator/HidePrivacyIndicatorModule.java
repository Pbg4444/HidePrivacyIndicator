package eu.pbg4444.hideprivacyindicator;

import android.util.Log;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import io.github.libxposed.api.XposedModule;

/**
 * Hides the camera / microphone / location indicators of ColorOS 17, written against
 * SystemUI 17.99.02. Only the indicators go away: the permission usage tracking behind them (and
 * with it the privacy dashboard) is not touched.
 */
public final class HidePrivacyIndicatorModule extends XposedModule {
    private static final String TAG = "HidePrivacyIndicator";
    private static final String SYSTEM_UI = "com.android.systemui";

    private static final String EVENT_COORDINATOR =
            "com.android.systemui.statusbar.events.SystemEventCoordinator";
    private static final String QS_PRIVACY_REPOSITORY =
            "com.oplus.systemui.qs.scenario.data.repository.OplusQSPrivacyRepository";
    private static final String HEADER_PRIVACY_CONTROLLER =
            "com.android.systemui.qs.HeaderPrivacyIconsController";

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!SYSTEM_UI.equals(param.getPackageName())) return;
        ClassLoader cl = param.getClassLoader();

        // Independent of each other: if an update breaks one, the others keep working.
        install("status bar dot", () -> hideStatusBarDot(cl));
        install("Quick Settings label", () -> hideQsLabel(cl));
        install("classic Quick Settings chip", () -> hideClassicQsChip(cl));
    }

    /**
     * This is the only place that creates a PrivacyEvent, for all permission types. Without the
     * event the status bar shows neither the icon chip nor the dot it shrinks into.
     */
    private void hideStatusBarDot(ClassLoader cl) throws ReflectiveOperationException {
        Method notifyChanged = Class.forName(EVENT_COORDINATOR, false, cl)
                .getDeclaredMethod("notifyPrivacyItemsChanged", boolean.class);

        hook(notifyChanged).setId("hpi_status_bar_dot").intercept(chain -> null);
        deoptimizeCallers(cl, EVENT_COORDINATOR + "$privacyStateListener$1", "onPrivacyItemsChanged");
    }

    /**
     * The label at the top of the separate Quick Settings panel. It shares its capsule with scenario
     * and security info, so only the list of apps using a permission is emptied.
     */
    private void hideQsLabel(ClassLoader cl) throws ReflectiveOperationException {
        Class<?> repository = Class.forName(QS_PRIVACY_REPOSITORY, false, cl);
        Method resolveElements = repository.getDeclaredMethod(
                "access$resolvePrivacyElementList", repository, List.class);

        hook(resolveElements).setId("hpi_qs_label").intercept(chain -> Collections.emptyList());
        deoptimizeCallers(cl, QS_PRIVACY_REPOSITORY + "$privacyElementList$2",
                "invoke", "invokeSuspend");
    }

    /** The chip in the header of the classic (notifications + Quick Settings in one) panel. */
    private void hideClassicQsChip(ClassLoader cl) throws ReflectiveOperationException {
        Method setChipVisibility = Class.forName(HEADER_PRIVACY_CONTROLLER, false, cl)
                .getDeclaredMethod("setChipVisibility", boolean.class);

        hook(setChipVisibility).setId("hpi_classic_qs_chip")
                .intercept(chain -> chain.proceed(new Object[]{false}));
        deoptimizeCallers(cl, HEADER_PRIVACY_CONTROLLER,
                "access$setChipVisibility", "onParentVisible");
        deoptimizeCallers(cl, HEADER_PRIVACY_CONTROLLER + "$picCallback$1",
                "onPrivacyItemsChanged", "onFlagMicCameraChanged", "onFlagLocationChanged");
    }

    /**
     * The hooked methods are small enough for ART to inline into their callers, which would bypass
     * the hook. A missing caller is not fatal: the hook itself is already in place.
     */
    private void deoptimizeCallers(ClassLoader cl, String className, String... methodNames) {
        List<String> names = List.of(methodNames);
        try {
            for (Method m : Class.forName(className, false, cl).getDeclaredMethods()) {
                if (names.contains(m.getName())) deoptimize(m);
            }
        } catch (ClassNotFoundException e) {
            log(Log.WARN, TAG, "Caller not found, hook may be bypassed: " + className);
        }
    }

    private void install(String name, Installer installer) {
        try {
            installer.install();
            log(Log.INFO, TAG, "Hooked: " + name);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "Not supported by this SystemUI version: " + name, t);
        }
    }

    private interface Installer {
        void install() throws ReflectiveOperationException;
    }
}
