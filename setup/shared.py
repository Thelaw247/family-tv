"""What 4-INSTALL and 6-START-FRESH both do on the TV."""
APP = "com.dewetluus.tvremote"
PKG = APP + "/io.github.maxhayim.webmote."


def helpers(tv):
    """The remote's service and listener switched on, whatever else is on staying on, and the button helper started."""
    svc = PKG + "RemoteService"
    out = tv(["s=$(settings get secure enabled_accessibility_services); case \":$s:\" in *:" + svc + ":*) ;; "
              ":null:|::) settings put secure enabled_accessibility_services " + svc + " ;; "
              "*) settings put secure enabled_accessibility_services \"$s:" + svc + "\" ;; esac; "
              "settings put secure accessibility_enabled 1; "
              "cmd notification allow_listener " + PKG + "Ears; dumpsys deviceidle whitelist +" + APP + "; "
              "appops set " + APP + " REQUEST_INSTALL_PACKAGES allow; "
              "settings get secure enabled_accessibility_services"])[1]
    # Presses real buttons for the remote until the TV is restarted; it only answers the remote's own user id.
    # Its own command, and the brackets: pkill -f would otherwise find its name in the shell that runs this, and stop that.
    tv(["pkill -f 'tvremote-key[s]'"])
    out += tv(["P=$(pm path " + APP + " | head -1 | cut -d: -f2); "
               "U=$(dumpsys package " + APP + " | grep -m1 -o 'userId=[0-9]*' | cut -d= -f2); echo helper for $U at $P; "
               "CLASSPATH=$P setsid nohup app_process /system/bin --nice-name=tvremote-keys "
               "io.github.maxhayim.webmote.KeyHelper $U </dev/null >/data/local/tmp/tvremote-keys.log 2>&1 & "
               "sleep 3; ps -A | grep tvremote-keys; cat /data/local/tmp/tvremote-keys.log"])[1]
    return out
