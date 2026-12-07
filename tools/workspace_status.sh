#!/bin/sh
# gerrit_plugin stamps each plugin's jar with its key and fails the build without it.
label=$(git describe --always --dirty 2>/dev/null || echo unknown)
echo "STABLE_BUILD_SUNBIRD_LABEL $label"
echo "STABLE_BUILD_OPENGRAPH_LABEL $label"
