// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

// RomM: hooks the RomM kit's streaming into Eden when the native library loads. The kit's own
// JNI (RomMJni.cpp) creates the engine; the opener reads through it once it exists.

#include "jni/romm/RomMVfsFile.h"

namespace {
struct InstallOnLoad {
    InstallOnLoad() {
        RomM::InstallEdenOpener();
    }
} install_on_load;
} // namespace
