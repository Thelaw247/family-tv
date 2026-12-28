"""What 4-INSTALL and 6-START-FRESH both do on the TV."""
import time

APP = "com.dewetluus.tvremote"
PKG = APP + "/io.github.maxhayim.webmote."


SERVICE = PKG + "RemoteService"


def serving(tv):
    """Whether the remote's page is being served: something of the app's listens on port 8080 (1F90)."""
    return " 0A " in tv(["cat /proc/net/tcp6 /proc/net/tcp | grep -i ':1F90 [0-9A-F]*:0000 0A'"])[1]


def wake(tv, tries=3):
    """
    Android sometimes leaves the remote's service off after its app was replaced, though Settings says it is on. Taken
    off the list and put back, it starts. True once the page is really there.
    """
    for _ in range(4):
        if serving(tv):
            return True
        time.sleep(2)
    for _ in range(tries):
        tv(["s=$(settings get secure enabled_accessibility_services); "
            "r=$(echo \"$s\" | tr ':' '\\n' | grep -v '^" + SERVICE + "$' | grep -v '^null$' | tr '\\n' ':' | sed 's/:*$//'); "
            "if [ -n \"$r\" ]; then settings put secure enabled_accessibility_services \"$r\"; "
            "else settings delete secure enabled_accessibility_services; fi; sleep 2; "
            "settings put secure enabled_accessibility_services \"" + SERVICE + "${r:+:$r}\"; "
            "settings put secure accessibility_enabled 1"])
        for _ in range(6):
            time.sleep(2)
            if serving(tv):
                return True
    return False


def helpers(tv):
    """The remote's service and listener switched on, whatever else is on staying on, and the button helper started."""
    svc = SERVICE
    # First and on its own: Android ends the app when this changes, and may then leave its service off.
    tv(["appops set " + APP + " REQUEST_INSTALL_PACKAGES allow; sleep 2"])
    out = tv(["s=$(settings get secure enabled_accessibility_services); case \":$s:\" in *:" + svc + ":*) ;; "
              ":null:|::) settings put secure enabled_accessibility_services " + svc + " ;; "
              "*) settings put secure enabled_accessibility_services \"$s:" + svc + "\" ;; esac; "
              "settings put secure accessibility_enabled 1; "
              "cmd notification allow_listener " + PKG + "Ears; dumpsys deviceidle whitelist +" + APP + "; "
              "settings get secure enabled_accessibility_services"])[1]
    out += "page served: %s\n" % wake(tv)
    # Presses real buttons for the remote until the TV is restarted; it only answers the remote's own user id.
    # Its own command, and the brackets: pkill -f would otherwise find its name in the shell that runs this, and stop that.
    tv(["pkill -f 'tvremote-key[s]'"])
    out += tv(["P=$(pm path " + APP + " | head -1 | cut -d: -f2); "
               "U=$(dumpsys package " + APP + " | grep -m1 -o 'userId=[0-9]*' | cut -d= -f2); echo helper for $U at $P; "
               "CLASSPATH=$P setsid nohup app_process /system/bin --nice-name=tvremote-keys "
               "io.github.maxhayim.webmote.KeyHelper $U </dev/null >/data/local/tmp/tvremote-keys.log 2>&1 & "
               "sleep 3; ps -A | grep tvremote-keys; cat /data/local/tmp/tvremote-keys.log"])[1]
    return out
