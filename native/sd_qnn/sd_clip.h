// CLIP byte-pair tokenizer (openai/clip-vit-large-patch14 vocab.json + merges.txt).
#pragma once

#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>

#include "sd_common.h"

namespace sdq {

class ClipTokenizer {
public:
    // Loads vocab.json and merges.txt from dir.
    bool load(const std::string& dir, Error* err);
    // Returns exactly kTokenCount ids: BOS, up to 75 text ids, EOS, then padToken padding.
    // padToken is kTokenEos for SD1.x (CLIP-L) and kTokenPadBang (id 0, "!") for SD2.x.
    std::vector<int32_t> encode(const std::string& text, int32_t padToken = kTokenEos);

private:
    std::vector<std::string> bpe(const std::string& wordBytes);
    void encodeWord(const std::string& wordBytes, std::vector<int32_t>* out);

    std::unordered_map<std::string, int32_t> vocab_;
    std::unordered_map<std::string, int> ranks_;
    std::unordered_map<std::string, std::vector<std::string>> cache_;
    std::string byteToUnicode_[256];
};

}  // namespace sdq
