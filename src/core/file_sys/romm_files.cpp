// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

#include "core/file_sys/romm_files.h"

#include <atomic>
#include <mutex>
#include <utility>

namespace FileSys::RomM {
namespace {
constexpr std::string_view PREFIX = "romm://";

struct Registry {
    std::mutex mutex;
    Opener opener;
};

// Constructed on first use, so an opener set from another file's static initializer is kept.
Registry& GetRegistry() {
    static Registry registry;
    return registry;
}

std::atomic<FrameListener> frame_listener{nullptr};
} // namespace

void SetOpener(Opener new_opener) {
    auto& registry = GetRegistry();
    std::scoped_lock lock{registry.mutex};
    registry.opener = std::move(new_opener);
}

void SetFrameListener(FrameListener listener) {
    frame_listener.store(listener);
}

void FrameShown() {
    if (const auto listener = frame_listener.load(std::memory_order_relaxed)) {
        listener();
    }
}

VirtualFile Open(std::string_view path) {
    if (!path.starts_with(PREFIX)) {
        return nullptr;
    }
    Opener opener;
    {
        auto& registry = GetRegistry();
        std::scoped_lock lock{registry.mutex};
        opener = registry.opener;
    }
    return opener ? opener(path) : nullptr;
}

} // namespace FileSys::RomM
