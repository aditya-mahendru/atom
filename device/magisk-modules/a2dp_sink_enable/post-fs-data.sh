#!/system/bin/sh
# Must run before the Bluetooth stack starts reading profile config at boot.
setprop bluetooth.profile.a2dp.sink.enabled true
