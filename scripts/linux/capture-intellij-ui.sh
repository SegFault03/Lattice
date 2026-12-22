#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
if [[ "${LATTICE_CAPTURE_SUPERVISED:-}" != 1 ]]; then
    exec python3 "$repo_root/scripts/processes.py" --command -- env LATTICE_CAPTURE_SUPERVISED=1 bash "${BASH_SOURCE[0]}" "$@"
fi
cd "$repo_root"

gradle_jvm_options="${GRADLE_OPTS:-}"
proxy_url="${HTTPS_PROXY:-${https_proxy:-${HTTP_PROXY:-${http_proxy:-}}}}"
if [[ -n "$proxy_url" ]]; then
    proxy_authority="${proxy_url#*://}"
    proxy_authority="${proxy_authority##*@}"
    proxy_host="${proxy_authority%%:*}"
    proxy_port="${proxy_authority##*:}"
    gradle_jvm_options="${gradle_jvm_options:+$gradle_jvm_options }-Dhttps.proxyHost=$proxy_host -Dhttps.proxyPort=$proxy_port -Dhttp.proxyHost=$proxy_host -Dhttp.proxyPort=$proxy_port"
fi
if [[ -r /etc/ssl/certs/java/cacerts ]]; then
    gradle_jvm_options="${gradle_jvm_options:+$gradle_jvm_options }-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"
fi
export GRADLE_OPTS="$gradle_jvm_options"

ui_java_options="-Dsun.java2d.uiScale=1.0 -Dide.ui.scale=1.0 -Djb.consents.confirmation.enabled=false -Dide.no.platform.update=true -Dide.show.tips.on.startup.default=false -Didea.trust.all.projects=true"
if [[ -n "${LATTICE_UI_MAVEN_REPOSITORY:-}" ]]; then
    ui_java_options+=" -Dlattice.maven.repository=$LATTICE_UI_MAVEN_REPOSITORY"
fi
if [[ -n "${LATTICE_UI_MAVEN_CENTRAL:-}" ]]; then
    ui_java_options+=" -Dlattice.maven.central=$LATTICE_UI_MAVEN_CENTRAL"
fi
if [[ -n "$proxy_url" ]]; then
    ui_java_options+=" -Dhttps.proxyHost=$proxy_host -Dhttps.proxyPort=$proxy_port -Dhttp.proxyHost=$proxy_host -Dhttp.proxyPort=$proxy_port -Dhttp.nonProxyHosts=localhost|127.*"
fi
if [[ -r /etc/ssl/certs/java/cacerts ]]; then
    ui_java_options+=" -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"
fi
export JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:+$JDK_JAVA_OPTIONS }$ui_java_options"

if command -v Xvfb >/dev/null 2>&1; then
    if ! command -v xdpyinfo >/dev/null 2>&1; then
        echo "xdpyinfo is required to wait for Xvfb; install x11-utils." >&2
        exit 2
    fi
    xvfb_display="${XVFB_DISPLAY:-:99}"
    display_number="${xvfb_display#:}"
    if [[ -e "/tmp/.X${display_number}-lock" || -S "/tmp/.X11-unix/X${display_number}" ]]; then
        echo "X display $xvfb_display is already in use; set XVFB_DISPLAY to a free display." >&2
        exit 2
    fi

    Xvfb "$xvfb_display" -screen 0 1920x1080x24 -dpi 96 -nolisten tcp -ac &
    xvfb_pid=$!
    window_manager_pid=""
    cleanup() {
        if [[ -n "$window_manager_pid" ]]; then
            kill "$window_manager_pid" 2>/dev/null || true
            wait "$window_manager_pid" 2>/dev/null || true
        fi
        kill "$xvfb_pid" 2>/dev/null || true
        wait "$xvfb_pid" 2>/dev/null || true
    }
    trap cleanup EXIT

    export DISPLAY="$xvfb_display"
    for attempt in {1..30}; do
        if xdpyinfo -display "$DISPLAY" >/dev/null 2>&1; then
            break
        fi
        if ! kill -0 "$xvfb_pid" 2>/dev/null; then
            echo "Xvfb exited before the display became ready." >&2
            exit 1
        fi
        sleep 1
    done
    if ! xdpyinfo -display "$DISPLAY" >/dev/null 2>&1; then
        echo "Timed out waiting for Xvfb display $DISPLAY." >&2
        exit 1
    fi
    # A real window manager supplies modal borders/title bars and honors IDE resizing.
    mkdir -p build
    if command -v xfwm4 >/dev/null 2>&1; then
        xfwm4 --compositor=off > build/ui-window-manager.log 2>&1 &
        window_manager_pid=$!
    elif command -v openbox >/dev/null 2>&1; then
        # The IDE's XAWT peer reports dialog locations offset by the openbox frame insets, so
        # robot clicks miss small targets. Frameless windows keep Swing and X11 coordinates equal.
        openbox_args=()
        if [[ -r /etc/xdg/openbox/rc.xml ]]; then
            # openbox switches desktops on Ctrl+Alt+arrows, which the IDE and the table editor bind.
            sed -e 's#<applications>#<applications><application class="*"><decor>no</decor></application>#' \
                -e '/<keybind key="C-A-\(Left\|Right\|Up\|Down\)">/,/<\/keybind>/d' \
                /etc/xdg/openbox/rc.xml > build/ui-openbox-rc.xml
            openbox_args=(--config-file "$repo_root/build/ui-openbox-rc.xml")
        fi
        openbox "${openbox_args[@]}" > build/ui-window-manager.log 2>&1 &
        window_manager_pid=$!
    else
        echo "No window manager found; modal title bars and desktop shadows may be absent." >&2
    fi
elif [[ -z "${DISPLAY:-}" ]]; then
    echo "Xvfb is required for a headless run. Install Xvfb or provide a graphical DISPLAY." >&2
    exit 1
else
    echo "Using existing display $DISPLAY; install Xvfb for the deterministic 1920x1080 run." >&2
fi

ide_args=()
if [[ -n "${LATTICE_UI_BUILD_IDE_HOME:-}" ]]; then
    ide_args+=("-Plattice.ide.home=$LATTICE_UI_BUILD_IDE_HOME")
fi
if [[ -n "${LATTICE_UI_IDE_HOME:-}" ]]; then
    ide_args+=("-Plattice.ui.ide.home=$LATTICE_UI_IDE_HOME")
fi
./gradlew --no-daemon uiScreenshotTest "${ide_args[@]}" "$@"
