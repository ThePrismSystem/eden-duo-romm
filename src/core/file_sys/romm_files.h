// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

// RomM: games streamed from a RomM server have paths of the form "romm://<file id>/<file name>".
// The frontend that owns the streaming engine registers an opener for them; without one, such
// paths don't exist.

#pragma once

#include <functional>
#include <string_view>

#include "core/file_sys/vfs/vfs_types.h"

namespace FileSys::RomM {

using Opener = std::function<VirtualFile(std::string_view path)>;

void SetOpener(Opener opener);

// Calls `listener` at the end of each frame of the game, for noting slow frames while streaming.
using FrameListener = void (*)();
void SetFrameListener(FrameListener listener);
void FrameShown();

// The streamed file at a romm:// path, or nullptr for any other path or one that can't open.
VirtualFile Open(std::string_view path);

} // namespace FileSys::RomM
