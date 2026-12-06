#!/bin/sh
# gerrit_plugin stamps its jar with this key and fails the build without it.
echo "STABLE_BUILD_SUNBIRD_LABEL $(git describe --always --dirty 2>/dev/null || echo unknown)"
