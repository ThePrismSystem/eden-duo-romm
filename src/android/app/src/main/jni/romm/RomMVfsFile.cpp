// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

#include "jni/romm/RomMVfsFile.h"

#include <utility>

#include "core/file_sys/romm_files.h"
#include "core/file_sys/vfs/vfs_vector.h"

namespace RomM {

VfsFile::VfsFile(std::unique_ptr<OpenFile> file, std::string name)
    : m_file(std::move(file)), m_name(std::move(name)) {}

VfsFile::~VfsFile() = default;

std::string VfsFile::GetName() const {
    return m_name;
}

std::size_t VfsFile::GetSize() const {
    return static_cast<std::size_t>(m_file->Size());
}

bool VfsFile::Resize(std::size_t) {
    return false;
}

// An empty folder: Eden looks for other files in it when it can't tell what this one is.
FileSys::VirtualDir VfsFile::GetContainingDirectory() const {
    return std::make_shared<FileSys::VectorVfsDirectory>();
}

bool VfsFile::IsWritable() const {
    return false;
}

bool VfsFile::IsReadable() const {
    return true;
}

std::size_t VfsFile::Read(u8* data, std::size_t length, std::size_t offset) const {
    return m_file->Read(offset, data, length);
}

std::size_t VfsFile::Write(const u8*, std::size_t, std::size_t) {
    return 0;
}

bool VfsFile::Rename(std::string_view) {
    return false;
}

void InstallEdenOpener() {
    FileSys::RomM::SetOpener([](std::string_view path) -> FileSys::VirtualFile {
        auto file = OpenFile::Open(path);
        if (!file) {
            return nullptr;
        }
        const auto slash = path.rfind('/');
        return std::make_shared<VfsFile>(std::move(file), std::string(path.substr(slash + 1)));
    });
    FileSys::RomM::SetFrameListener(FrameShown);
}

} // namespace RomM
