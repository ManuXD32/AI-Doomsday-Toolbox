#pragma once

#include <cstdint>

namespace sdq {
// Writes an 8-bit RGB PNG. Returns false when the file cannot be written.
bool writePng(const char* path, int width, int height, const uint8_t* rgb);
}  // namespace sdq
