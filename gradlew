#!/usr/bin/env sh
# Convenience wrapper delegating to system/container gradle when gradle-wrapper.jar is absent
exec gradle "$@"
