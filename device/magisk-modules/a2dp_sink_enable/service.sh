#!/system/bin/sh
# Belt-and-suspenders: re-assert after full boot in case anything reset it.
setprop bluetooth.profile.a2dp.sink.enabled true
