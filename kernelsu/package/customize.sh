SKIPMOUNT=true
[ "$ARCH" = arm64 ] || abort "ARM64 required"
[ "$(getprop ro.product.model)" = NX809J ] || abort "NX809J required"
[ "$(getprop ro.build.display.id)" = REDMAGICOS11.5.9_GB ] || abort "Unsupported firmware"
