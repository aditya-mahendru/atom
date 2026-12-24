#!/system/bin/sh
# bootanim starts (~2.2s, confirmed via dmesg on this device) before this module's own /product
# bind-mount completes (~3.5s) - non-/system partitions mount via Magisk's post-fs-data script,
# not the earlier ramdisk-stage trick /system itself gets - so the very first bootanim run always
# reads the stock file. This "late_start service" script runs at ~4.7s, by which point the mount
# is already in place and bootanim is still mid-animation (it runs until ~9.9s naturally):
# restarting it here makes it replay with our overlay in place, well before boot finishes.
resetprop ctl.restart bootanim
