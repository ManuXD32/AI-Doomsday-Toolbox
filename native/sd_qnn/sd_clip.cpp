#include "sd_clip.h"

#include <fstream>
#include <sstream>

namespace sdq {
namespace {

void appendUtf8(std::string* out, uint32_t cp) {
    if (cp < 0x80) {
        out->push_back(static_cast<char>(cp));
    } else if (cp < 0x800) {
        out->push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out->push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp < 0x10000) {
        out->push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out->push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out->push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else {
        out->push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out->push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out->push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out->push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

// Decodes one UTF-8 code point at s[i]; advances i. Invalid bytes decode as U+FFFD.
uint32_t nextCodePoint(const std::string& s, size_t* i) {
    const unsigned char c = static_cast<unsigned char>(s[*i]);
    int extra = 0;
    uint32_t cp = 0xFFFD;
    if (c < 0x80) {
        cp = c;
    } else if ((c & 0xE0) == 0xC0) {
        cp = c & 0x1F;
        extra = 1;
    } else if ((c & 0xF0) == 0xE0) {
        cp = c & 0x0F;
        extra = 2;
    } else if ((c & 0xF8) == 0xF0) {
        cp = c & 0x07;
        extra = 3;
    }
    ++*i;
    for (int k = 0; k < extra; ++k) {
        if (*i >= s.size() || (static_cast<unsigned char>(s[*i]) & 0xC0) != 0x80) return 0xFFFD;
        cp = (cp << 6) | (static_cast<unsigned char>(s[*i]) & 0x3F);
        ++*i;
    }
    return cp;
}

bool isSpace(uint32_t cp) {
    return cp == ' ' || (cp >= 9 && cp <= 13) || cp == 0x85 || cp == 0xA0 || cp == 0x1680 ||
           (cp >= 0x2000 && cp <= 0x200A) || cp == 0x2028 || cp == 0x2029 || cp == 0x202F ||
           cp == 0x205F || cp == 0x3000;
}

bool isAsciiDigit(uint32_t cp) { return cp >= '0' && cp <= '9'; }

// Approximation of \p{L}: ASCII letters plus non-ASCII code points outside the common
// punctuation/symbol blocks. Documented in docs/snapdragon-npu-image-engine.md.
bool isLetter(uint32_t cp) {
    if (cp < 0x80) return (cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z');
    if (cp < 0xAA) return false;
    if (cp == 0xD7 || cp == 0xF7) return false;
    if (cp >= 0xAB && cp <= 0xB4) return false;  // Latin-1 punctuation and symbols
    if (cp >= 0xB6 && cp <= 0xB9) return false;
    if (cp == 0xBB || (cp >= 0xBC && cp <= 0xBF)) return false;
    if (cp >= 0x2000 && cp <= 0x2BFF) return false;  // punctuation, symbols, arrows, shapes
    if (cp >= 0x3000 && cp <= 0x303F) return false;  // CJK punctuation
    if (cp >= 0xFE00 && cp <= 0xFE0F) return false;  // variation selectors
    if (cp >= 0x1F000 && cp <= 0x1FAFF) return false;  // emoji
    return true;
}

uint32_t lowerCp(uint32_t cp) {
    if (cp >= 'A' && cp <= 'Z') return cp + 32;
    if (cp >= 0xC0 && cp <= 0xDE && cp != 0xD7) return cp + 32;
    return cp;
}

// Minimal parser for a flat {"token": id, ...} JSON object.
bool parseVocab(const std::string& s, std::unordered_map<std::string, int32_t>* out) {
    size_t i = 0;
    auto skipWs = [&]() {
        while (i < s.size() && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) ++i;
    };
    skipWs();
    if (i >= s.size() || s[i] != '{') return false;
    ++i;
    while (true) {
        skipWs();
        if (i < s.size() && s[i] == '}') return true;
        if (i >= s.size() || s[i] != '"') return false;
        ++i;
        std::string key;
        while (i < s.size() && s[i] != '"') {
            if (s[i] == '\\') {
                if (i + 1 >= s.size()) return false;
                const char e = s[i + 1];
                i += 2;
                switch (e) {
                    case 'n': key.push_back('\n'); break;
                    case 't': key.push_back('\t'); break;
                    case 'r': key.push_back('\r'); break;
                    case 'b': key.push_back('\b'); break;
                    case 'f': key.push_back('\f'); break;
                    case 'u': {
                        auto hex4 = [&](size_t at, uint32_t* v) {
                            if (at + 4 > s.size()) return false;
                            *v = 0;
                            for (int k = 0; k < 4; ++k) {
                                const char h = s[at + k];
                                *v <<= 4;
                                if (h >= '0' && h <= '9') *v |= h - '0';
                                else if (h >= 'a' && h <= 'f') *v |= h - 'a' + 10;
                                else if (h >= 'A' && h <= 'F') *v |= h - 'A' + 10;
                                else return false;
                            }
                            return true;
                        };
                        uint32_t cp = 0;
                        if (!hex4(i, &cp)) return false;
                        i += 4;
                        if (cp >= 0xD800 && cp <= 0xDBFF && i + 6 <= s.size() && s[i] == '\\' &&
                            s[i + 1] == 'u') {
                            uint32_t lo = 0;
                            if (!hex4(i + 2, &lo)) return false;
                            i += 6;
                            cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                        }
                        appendUtf8(&key, cp);
                        break;
                    }
                    default: key.push_back(e); break;  // \" \\ \/
                }
            } else {
                key.push_back(s[i++]);
            }
        }
        if (i >= s.size()) return false;
        ++i;  // closing quote
        skipWs();
        if (i >= s.size() || s[i] != ':') return false;
        ++i;
        skipWs();
        const size_t numStart = i;
        while (i < s.size() && s[i] >= '0' && s[i] <= '9') ++i;
        if (numStart == i) return false;
        (*out)[key] = static_cast<int32_t>(std::stol(s.substr(numStart, i - numStart)));
        skipWs();
        if (i < s.size() && s[i] == ',') ++i;
    }
}

bool readFile(const std::string& path, std::string* out) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return false;
    std::ostringstream ss;
    ss << f.rdbuf();
    *out = ss.str();
    return true;
}

}  // namespace

bool ClipTokenizer::load(const std::string& dir, Error* err) {
    std::string vocabText;
    if (!readFile(dir + "/vocab.json", &vocabText) || !parseVocab(vocabText, &vocab_) ||
        vocab_.size() < 40000) {
        err->set(kExitModel, "cannot read tokenizer vocab.json in " + dir);
        return false;
    }
    std::string mergesText;
    if (!readFile(dir + "/merges.txt", &mergesText)) {
        err->set(kExitModel, "cannot read tokenizer merges.txt in " + dir);
        return false;
    }
    std::istringstream lines(mergesText);
    std::string line;
    int rank = 0;
    bool first = true;
    while (std::getline(lines, line)) {
        if (first) {
            first = false;
            if (line.rfind("#version", 0) == 0) continue;
        }
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty()) continue;
        ranks_.emplace(line, rank++);
    }
    if (ranks_.size() < 40000) {
        err->set(kExitModel, "merges.txt in " + dir + " looks truncated");
        return false;
    }
    // GPT-2/CLIP bytes_to_unicode: printable bytes map to themselves, the rest to U+0100...
    int n = 0;
    for (int b = 0; b < 256; ++b) {
        const bool printable = (b >= '!' && b <= '~') || (b >= 0xA1 && b <= 0xAC) || (b >= 0xAE);
        std::string u;
        appendUtf8(&u, printable ? static_cast<uint32_t>(b) : static_cast<uint32_t>(256 + n++));
        byteToUnicode_[b] = u;
    }
    return true;
}

std::vector<std::string> ClipTokenizer::bpe(const std::string& wordBytes) {
    const auto hit = cache_.find(wordBytes);
    if (hit != cache_.end()) return hit->second;
    std::vector<std::string> syms;
    syms.reserve(wordBytes.size());
    for (unsigned char b : wordBytes) syms.push_back(byteToUnicode_[b]);
    if (!syms.empty()) syms.back() += "</w>";
    while (syms.size() > 1) {
        int best = -1;
        size_t bestAt = 0;
        for (size_t i = 0; i + 1 < syms.size(); ++i) {
            const auto r = ranks_.find(syms[i] + " " + syms[i + 1]);
            if (r != ranks_.end() && (best < 0 || r->second < best)) {
                best = r->second;
                bestAt = i;
            }
        }
        if (best < 0) break;
        const std::string a = syms[bestAt];
        const std::string b = syms[bestAt + 1];
        std::vector<std::string> merged;
        merged.reserve(syms.size());
        for (size_t i = 0; i < syms.size(); ++i) {
            if (i + 1 < syms.size() && syms[i] == a && syms[i + 1] == b) {
                merged.push_back(a + b);
                ++i;
            } else {
                merged.push_back(syms[i]);
            }
        }
        syms.swap(merged);
    }
    cache_[wordBytes] = syms;
    return syms;
}

void ClipTokenizer::encodeWord(const std::string& wordBytes, std::vector<int32_t>* out) {
    for (const std::string& piece : bpe(wordBytes)) {
        const auto v = vocab_.find(piece);
        if (v != vocab_.end()) out->push_back(v->second);
    }
}

std::vector<int32_t> ClipTokenizer::encode(const std::string& raw, int32_t padToken) {
    // Lowercase (ASCII + Latin-1) and decode to code points; whitespace is skipped.
    std::string text;
    for (size_t i = 0; i < raw.size();) {
        const uint32_t cp = nextCodePoint(raw, &i);
        appendUtf8(&text, lowerCp(cp));
    }
    std::vector<int32_t> ids;
    size_t i = 0;
    static const char* kContractions[] = {"'s", "'t", "'re", "'ve", "'m", "'ll", "'d"};
    while (i < text.size() && ids.size() < static_cast<size_t>(kTokenCount - 2)) {
        // Special tokens written literally.
        if (text.compare(i, 15, "<|startoftext|>") == 0) {
            ids.push_back(kTokenBos);
            i += 15;
            continue;
        }
        if (text.compare(i, 13, "<|endoftext|>") == 0) {
            ids.push_back(kTokenEos);
            i += 13;
            continue;
        }
        size_t j = i;
        const uint32_t cp = nextCodePoint(text, &j);
        if (isSpace(cp)) {
            i = j;
            continue;
        }
        bool matched = false;
        for (const char* c : kContractions) {
            const size_t len = std::char_traits<char>::length(c);
            if (text.compare(i, len, c) == 0) {
                encodeWord(std::string(c), &ids);
                i += len;
                matched = true;
                break;
            }
        }
        if (matched) continue;
        size_t end = j;
        if (isLetter(cp)) {
            while (end < text.size()) {
                size_t k = end;
                if (!isLetter(nextCodePoint(text, &k))) break;
                end = k;
            }
        } else if (isAsciiDigit(cp)) {
            // single digit token
        } else {
            while (end < text.size()) {
                size_t k = end;
                const uint32_t c2 = nextCodePoint(text, &k);
                if (isSpace(c2) || isLetter(c2) || isAsciiDigit(c2)) break;
                end = k;
            }
        }
        encodeWord(text.substr(i, end - i), &ids);
        i = end;
    }
    std::vector<int32_t> out;
    out.reserve(kTokenCount);
    out.push_back(kTokenBos);
    for (int32_t id : ids) {
        if (static_cast<int>(out.size()) >= kTokenCount - 1) break;
        out.push_back(id);
    }
    out.push_back(kTokenEos);
    while (static_cast<int>(out.size()) < kTokenCount) out.push_back(padToken);
    return out;
}

}  // namespace sdq
