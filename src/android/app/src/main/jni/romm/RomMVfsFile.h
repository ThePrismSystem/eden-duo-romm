// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

// RomM: a read-only VfsFile over a file the RomM kit streams from a RomM server.

#pragma once

#include <memory>
#include <string>

#include "RomMEngine.h"
#include "core/file_sys/vfs/vfs.h"

namespace RomM {

class VfsFile final : public FileSys::VfsFile {
public:
    VfsFile(std::unique_ptr<OpenFile> file, std::string name);
    ~VfsFile() override;

    std::string GetName() const override;
    std::size_t GetSize() const override;
    bool Resize(std::size_t new_size) override;
    FileSys::VirtualDir GetContainingDirectory() const override;
    bool IsWritable() const override;
    bool IsReadable() const override;
    std::size_t Read(u8* data, std::size_t length, std::size_t offset) const override;
    std::size_t Write(const u8* data, std::size_t length, std::size_t offset) override;
    bool Rename(std::string_view name) override;

private:
    std::unique_ptr<OpenFile> m_file;
    std::string m_name;
};

// Registers romm:// paths with Eden's file system; done once when the library loads.
void InstallEdenOpener();

} // namespace RomM
