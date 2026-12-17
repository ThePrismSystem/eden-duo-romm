// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

#include "core/file_sys/romm_files.h"

#include <mutex>
#include <utility>

namespace FileSys::RomM {
namespace {
constexpr std::string_view PREFIX = "romm://";

std::mutex opener_mutex;
Opener opener;
} // namespace

void SetOpener(Opener new_opener) {
    std::scoped_lock lock{opener_mutex};
    opener = std::move(new_opener);
}

VirtualFile Open(std::string_view path) {
    if (!path.starts_with(PREFIX)) {
        return nullptr;
    }
    Opener current;
    {
        std::scoped_lock lock{opener_mutex};
        current = opener;
    }
    return current ? current(path) : nullptr;
}

} // namespace FileSys::RomM
