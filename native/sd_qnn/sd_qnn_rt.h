// Thin wrapper over the QAIRT (QNN) HTP backend: dlopen, context-binary load, graph execute.
// QNN headers come from the QAIRT SDK (see tools/build_sd_qnn.sh); they are not vendored.
#pragma once

#include <memory>
#include <string>
#include <vector>

#include "sd_common.h"
#include "sd_sched.h"

namespace sdq {

enum class DType { U16, F32, I32, Other };

struct TensorSpec {
    std::string name;
    DType dtype = DType::Other;
    std::vector<uint32_t> dims;
    QParams quant;
    size_t elements() const;
    size_t bytes() const;
};

class RuntimeImpl;
class ModelImpl;

class Runtime {
public:
    Runtime();
    ~Runtime();
    // Sets ADSP_LIBRARY_PATH/DSP_LIBRARY_PATH (skelDir first) and dlopens the QNN libraries.
    // htpArch ("v75", "v79", ...) picks the libQnnHtp<arch>Stub.so that is preloaded.
    bool init(const std::string& runtimeDir, const std::string& skelDir, const std::string& htpArch,
              Error* err);
    RuntimeImpl* impl() { return impl_.get(); }

private:
    std::unique_ptr<RuntimeImpl> impl_;
};

class Model {
public:
    Model();
    ~Model();
    // Loads a context binary (mmap), creates the context and retrieves its single graph.
    bool load(Runtime* rt, const std::string& path, Error* err);
    const std::vector<TensorSpec>& inputs() const;
    const std::vector<TensorSpec>& outputs() const;
    const TensorSpec* input(const std::string& name) const;
    const TensorSpec* output(const std::string& name) const;
    // in/out buffers are given in graph input/output order and must match TensorSpec::bytes().
    bool execute(const std::vector<const void*>& in, const std::vector<void*>& out, Error* err);

private:
    std::unique_ptr<ModelImpl> impl_;
};

}  // namespace sdq
