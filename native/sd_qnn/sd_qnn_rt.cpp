#include "sd_qnn_rt.h"

#include <dlfcn.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstdlib>
#include <cstring>

#include "HTP/QnnHtpDevice.h"
#include "QnnInterface.h"
#include "System/QnnSystemInterface.h"

namespace sdq {

size_t TensorSpec::elements() const {
    size_t n = 1;
    for (uint32_t d : dims) n *= d;
    return n;
}

size_t TensorSpec::bytes() const {
    switch (dtype) {
        case DType::U16: return elements() * 2;
        case DType::F32:
        case DType::I32: return elements() * 4;
        default: return 0;
    }
}

namespace {

std::string prependPaths(const std::string& first, const char* name) {
    static const char* kDefaults =
        ";/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp";
    std::string v = first + kDefaults;
    const char* old = std::getenv(name);
    if (old != nullptr && *old != '\0') v += std::string(";") + old;
    return v;
}

DType mapDType(Qnn_DataType_t t) {
    switch (t) {
        case QNN_DATATYPE_UFIXED_POINT_16:
        case QNN_DATATYPE_UINT_16: return DType::U16;
        case QNN_DATATYPE_FLOAT_32: return DType::F32;
        case QNN_DATATYPE_INT_32:
        case QNN_DATATYPE_UINT_32: return DType::I32;
        default: return DType::Other;
    }
}

// Qnn_Tensor_t is a versioned union; these helpers read and write the active member.
Qnn_DataType_t tensorDataType(const Qnn_Tensor_t& t) {
    return t.version == QNN_TENSOR_VERSION_2 ? t.v2.dataType : t.v1.dataType;
}
const char* tensorName(const Qnn_Tensor_t& t) {
    return t.version == QNN_TENSOR_VERSION_2 ? t.v2.name : t.v1.name;
}
uint32_t tensorRank(const Qnn_Tensor_t& t) {
    return t.version == QNN_TENSOR_VERSION_2 ? t.v2.rank : t.v1.rank;
}
uint32_t* tensorDims(const Qnn_Tensor_t& t) {
    return t.version == QNN_TENSOR_VERSION_2 ? t.v2.dimensions : t.v1.dimensions;
}
Qnn_QuantizeParams_t tensorQuant(const Qnn_Tensor_t& t) {
    return t.version == QNN_TENSOR_VERSION_2 ? t.v2.quantizeParams : t.v1.quantizeParams;
}
void setClientBuf(Qnn_Tensor_t* t, void* data, uint32_t size) {
    Qnn_ClientBuffer_t buf;
    buf.data = data;
    buf.dataSize = size;
    if (t->version == QNN_TENSOR_VERSION_2) {
        t->v2.memType = QNN_TENSORMEMTYPE_RAW;
        t->v2.clientBuf = buf;
    } else {
        t->v1.memType = QNN_TENSORMEMTYPE_RAW;
        t->v1.clientBuf = buf;
    }
}
void setTensorName(Qnn_Tensor_t* t, const char* name, uint32_t* dims) {
    if (t->version == QNN_TENSOR_VERSION_2) {
        t->v2.name = name;
        t->v2.dimensions = dims;
    } else {
        t->v1.name = name;
        t->v1.dimensions = dims;
    }
}

}  // namespace

class RuntimeImpl {
public:
    ~RuntimeImpl() {
        if (perfId != 0 && perfInfra != nullptr) perfInfra->destroyPowerConfigId(perfId);
        if (iface != nullptr) {
            if (device != nullptr && iface->deviceFree != nullptr) iface->deviceFree(device);
            if (backend != nullptr) iface->backendFree(backend);
        }
        // The libraries stay mapped until process exit: unloading the HTP backend while the
        // DSP session is shutting down is not worth the risk.
    }

    // Best effort: ask the HTP for performance mode (burst). Failures are ignored.
    void requestBurst() {
        if (iface->deviceGetInfrastructure == nullptr) return;
        QnnDevice_Infrastructure_t infra = nullptr;
        if (iface->deviceGetInfrastructure(&infra) != QNN_SUCCESS || infra == nullptr) return;
        auto* htp = reinterpret_cast<QnnHtpDevice_Infrastructure_t*>(infra);
        if (htp->infraType != QNN_HTP_DEVICE_INFRASTRUCTURE_TYPE_PERF) return;
        QnnHtpDevice_PerfInfrastructure_t* perf = &htp->perfInfra;
        if (perf->createPowerConfigId == nullptr || perf->setPowerConfig == nullptr) return;
        uint32_t id = 0;
        if (perf->createPowerConfigId(0, 0, &id) != QNN_SUCCESS) return;
        QnnHtpPerfInfrastructure_PowerConfig_t cfg;
        std::memset(&cfg, 0, sizeof(cfg));
        cfg.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_DCVS_V3;
        auto& d = cfg.dcvsV3Config;
        d.contextId = id;
        d.setDcvsEnable = 1;
        d.dcvsEnable = 0;
        d.powerMode = QNN_HTP_PERF_INFRASTRUCTURE_POWERMODE_PERFORMANCE_MODE;
        d.setSleepLatency = 1;
        d.sleepLatency = 40;
        d.setSleepDisable = 1;
        d.sleepDisable = 1;
        d.setBusParams = 1;
        d.busVoltageCornerMin = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        d.busVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        d.busVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        d.setCoreParams = 1;
        d.coreVoltageCornerMin = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        d.coreVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        d.coreVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
        const QnnHtpPerfInfrastructure_PowerConfig_t* list[] = {&cfg, nullptr};
        if (perf->setPowerConfig(id, list) == QNN_SUCCESS) {
            perfId = id;
            perfInfra = perf;
        } else {
            perf->destroyPowerConfigId(id);
        }
    }

    const QNN_INTERFACE_VER_TYPE* iface = nullptr;
    const QNN_SYSTEM_INTERFACE_VER_TYPE* sys = nullptr;
    Qnn_BackendHandle_t backend = nullptr;
    Qnn_DeviceHandle_t device = nullptr;
    uint32_t perfId = 0;
    QnnHtpDevice_PerfInfrastructure_t* perfInfra = nullptr;
};

Runtime::Runtime() : impl_(new RuntimeImpl()) {}
Runtime::~Runtime() = default;

bool Runtime::init(const std::string& runtimeDir, const std::string& skelDir,
                   const std::string& htpArch, Error* err) {
    // Must happen before the first dlopen of the HTP backend: it reads these at load time.
    setenv("ADSP_LIBRARY_PATH", prependPaths(skelDir, "ADSP_LIBRARY_PATH").c_str(), 1);
    setenv("DSP_LIBRARY_PATH", prependPaths(skelDir, "DSP_LIBRARY_PATH").c_str(), 1);

    // Preload the stub by absolute path so the backend's by-name dlopen finds the loaded
    // library (bionic matches loaded libraries by SONAME). Missing on the x86 simulator: fine.
    std::string stubArch = htpArch;
    if (!stubArch.empty()) stubArch[0] = 'V';  // "v75" -> "V75"
    dlopen((runtimeDir + "/libQnnHtp" + stubArch + "Stub.so").c_str(), RTLD_NOW | RTLD_GLOBAL);

    void* sysLib = dlopen((runtimeDir + "/libQnnSystem.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (sysLib == nullptr) {
        err->set(kExitRuntime, std::string("dlopen libQnnSystem.so failed: ") + dlerror());
        return false;
    }
    void* htpLib = dlopen((runtimeDir + "/libQnnHtp.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (htpLib == nullptr) {
        err->set(kExitRuntime, std::string("dlopen libQnnHtp.so failed: ") + dlerror());
        return false;
    }
    using GetProviders = Qnn_ErrorHandle_t (*)(const QnnInterface_t***, uint32_t*);
    using GetSysProviders = Qnn_ErrorHandle_t (*)(const QnnSystemInterface_t***, uint32_t*);
    auto getProviders = reinterpret_cast<GetProviders>(dlsym(htpLib, "QnnInterface_getProviders"));
    auto getSysProviders =
        reinterpret_cast<GetSysProviders>(dlsym(sysLib, "QnnSystemInterface_getProviders"));
    if (getProviders == nullptr || getSysProviders == nullptr) {
        err->set(kExitRuntime, "QNN getProviders symbols missing");
        return false;
    }
    const QnnInterface_t** providers = nullptr;
    uint32_t count = 0;
    if (getProviders(&providers, &count) != QNN_SUCCESS || count == 0) {
        err->set(kExitRuntime, "QnnInterface_getProviders failed");
        return false;
    }
    for (uint32_t i = 0; i < count; ++i) {
        if (providers[i]->apiVersion.coreApiVersion.major == QNN_API_VERSION_MAJOR &&
            providers[i]->apiVersion.coreApiVersion.minor >= QNN_API_VERSION_MINOR) {
            impl_->iface = &providers[i]->QNN_INTERFACE_VER_NAME;
            break;
        }
    }
    const QnnSystemInterface_t** sysProviders = nullptr;
    if (getSysProviders(&sysProviders, &count) != QNN_SUCCESS || count == 0) {
        err->set(kExitRuntime, "QnnSystemInterface_getProviders failed");
        return false;
    }
    for (uint32_t i = 0; i < count; ++i) {
        if (sysProviders[i]->systemApiVersion.major == QNN_SYSTEM_API_VERSION_MAJOR &&
            sysProviders[i]->systemApiVersion.minor >= QNN_SYSTEM_API_VERSION_MINOR) {
            impl_->sys = &sysProviders[i]->QNN_SYSTEM_INTERFACE_VER_NAME;
            break;
        }
    }
    if (impl_->iface == nullptr || impl_->sys == nullptr) {
        err->set(kExitRuntime, "no compatible QNN interface version in the runtime libraries");
        return false;
    }
    if (impl_->iface->backendCreate(nullptr, nullptr, &impl_->backend) != QNN_SUCCESS) {
        err->set(kExitRuntime, "QnnBackend_create failed");
        return false;
    }
    if (impl_->iface->deviceCreate != nullptr) {
        // A null device is tolerated by some backends; the HTP backend needs the call.
        const Qnn_ErrorHandle_t e = impl_->iface->deviceCreate(nullptr, nullptr, &impl_->device);
        if (e != QNN_SUCCESS) {
            err->set(kExitRuntime, "QnnDevice_create failed (HTP/DSP not reachable, error " +
                                       std::to_string(static_cast<long long>(e)) + ")");
            return false;
        }
    }
    impl_->requestBurst();
    return true;
}

class ModelImpl {
public:
    ~ModelImpl() {
        if (context != nullptr && rt != nullptr) rt->iface->contextFree(context, nullptr);
        if (map != nullptr && map != MAP_FAILED) munmap(map, mapSize);
    }
    RuntimeImpl* rt = nullptr;
    void* map = nullptr;
    size_t mapSize = 0;
    Qnn_ContextHandle_t context = nullptr;
    Qnn_GraphHandle_t graph = nullptr;
    std::vector<TensorSpec> inSpecs, outSpecs;
    // Tensor prototypes with names/dimensions pointing into the owned vectors below.
    std::vector<Qnn_Tensor_t> inProto, outProto;
    std::vector<std::string> names;
    std::vector<std::vector<uint32_t>> dimStore;

    bool describe(const Qnn_Tensor_t* tensors, uint32_t n, std::vector<TensorSpec>* specs,
                  std::vector<Qnn_Tensor_t>* protos) {
        for (uint32_t i = 0; i < n; ++i) {
            TensorSpec s;
            s.name = tensorName(tensors[i]) != nullptr ? tensorName(tensors[i]) : "";
            s.dtype = mapDType(tensorDataType(tensors[i]));
            const uint32_t rank = tensorRank(tensors[i]);
            s.dims.assign(tensorDims(tensors[i]), tensorDims(tensors[i]) + rank);
            const Qnn_QuantizeParams_t q = tensorQuant(tensors[i]);
            if (q.quantizationEncoding == QNN_QUANTIZATION_ENCODING_SCALE_OFFSET) {
                s.quant.scale = q.scaleOffsetEncoding.scale;
                s.quant.offset = q.scaleOffsetEncoding.offset;
            }
            specs->push_back(s);
            Qnn_Tensor_t p = tensors[i];
            names.push_back(s.name);
            dimStore.push_back(s.dims);
            protos->push_back(p);
        }
        return true;
    }
};

Model::Model() : impl_(new ModelImpl()) {}
Model::~Model() = default;

const std::vector<TensorSpec>& Model::inputs() const { return impl_->inSpecs; }
const std::vector<TensorSpec>& Model::outputs() const { return impl_->outSpecs; }

const TensorSpec* Model::input(const std::string& name) const {
    for (const auto& s : impl_->inSpecs) if (s.name == name) return &s;
    return nullptr;
}
const TensorSpec* Model::output(const std::string& name) const {
    for (const auto& s : impl_->outSpecs) if (s.name == name) return &s;
    return nullptr;
}

bool Model::load(Runtime* rt, const std::string& path, Error* err) {
    ModelImpl& m = *impl_;
    m.rt = rt->impl();
    const int fd = open(path.c_str(), O_RDONLY);
    if (fd < 0) {
        err->set(kExitModel, "cannot open " + path);
        return false;
    }
    struct stat st;
    if (fstat(fd, &st) != 0 || st.st_size <= 0) {
        close(fd);
        err->set(kExitModel, "cannot stat " + path);
        return false;
    }
    m.mapSize = static_cast<size_t>(st.st_size);
    m.map = mmap(nullptr, m.mapSize, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (m.map == MAP_FAILED) {
        m.map = nullptr;
        err->set(kExitModel, "cannot map " + path);
        return false;
    }
    const auto* sys = m.rt->sys;
    QnnSystemContext_Handle_t sysCtx = nullptr;
    if (sys->systemContextCreate(&sysCtx) != QNN_SUCCESS) {
        err->set(kExitRuntime, "QnnSystemContext_create failed");
        return false;
    }
    const QnnSystemContext_BinaryInfo_t* info = nullptr;
    Qnn_ContextBinarySize_t infoSize = 0;
    bool ok = false;
    std::string graphName;
    if (sys->systemContextGetBinaryInfo(sysCtx, m.map, m.mapSize, &info, &infoSize) ==
            QNN_SUCCESS &&
        info != nullptr) {
        uint32_t numGraphs = 0;
        const QnnSystemContext_GraphInfo_t* graphs = nullptr;
        switch (info->version) {
            case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_1:
                numGraphs = info->contextBinaryInfoV1.numGraphs;
                graphs = info->contextBinaryInfoV1.graphs;
                break;
            case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_2:
                numGraphs = info->contextBinaryInfoV2.numGraphs;
                graphs = info->contextBinaryInfoV2.graphs;
                break;
            case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_3:
                numGraphs = info->contextBinaryInfoV3.numGraphs;
                graphs = info->contextBinaryInfoV3.graphs;
                break;
            default: break;
        }
        if (numGraphs >= 1 && graphs != nullptr) {
            const Qnn_Tensor_t* in = nullptr;
            const Qnn_Tensor_t* out = nullptr;
            uint32_t nIn = 0, nOut = 0;
            const char* gname = nullptr;
            switch (graphs[0].version) {
                case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_1:
                    gname = graphs[0].graphInfoV1.graphName;
                    in = graphs[0].graphInfoV1.graphInputs;
                    nIn = graphs[0].graphInfoV1.numGraphInputs;
                    out = graphs[0].graphInfoV1.graphOutputs;
                    nOut = graphs[0].graphInfoV1.numGraphOutputs;
                    break;
                case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_2:
                    gname = graphs[0].graphInfoV2.graphName;
                    in = graphs[0].graphInfoV2.graphInputs;
                    nIn = graphs[0].graphInfoV2.numGraphInputs;
                    out = graphs[0].graphInfoV2.graphOutputs;
                    nOut = graphs[0].graphInfoV2.numGraphOutputs;
                    break;
                case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_3:
                    gname = graphs[0].graphInfoV3.graphName;
                    in = graphs[0].graphInfoV3.graphInputs;
                    nIn = graphs[0].graphInfoV3.numGraphInputs;
                    out = graphs[0].graphInfoV3.graphOutputs;
                    nOut = graphs[0].graphInfoV3.numGraphOutputs;
                    break;
                default: break;
            }
            if (gname != nullptr && in != nullptr && out != nullptr) {
                graphName = gname;
                m.names.reserve(nIn + nOut);
                m.dimStore.reserve(nIn + nOut);
                ok = m.describe(in, nIn, &m.inSpecs, &m.inProto) &&
                     m.describe(out, nOut, &m.outSpecs, &m.outProto);
                // Re-point names and dimensions at storage that outlives the system context.
                for (size_t i = 0; i < m.inProto.size(); ++i)
                    setTensorName(&m.inProto[i], m.names[i].c_str(), m.dimStore[i].data());
                for (size_t i = 0; i < m.outProto.size(); ++i)
                    setTensorName(&m.outProto[i], m.names[m.inProto.size() + i].c_str(),
                                  m.dimStore[m.inProto.size() + i].data());
            }
        }
    }
    sys->systemContextFree(sysCtx);
    if (!ok) {
        err->set(kExitModel, "cannot read graph metadata of " + path);
        return false;
    }
    for (const auto& s : m.inSpecs) {
        if (s.dtype == DType::Other) {
            err->set(kExitModel, "unsupported input dtype for tensor " + s.name);
            return false;
        }
    }
    for (const auto& s : m.outSpecs) {
        if (s.dtype == DType::Other) {
            err->set(kExitModel, "unsupported output dtype for tensor " + s.name);
            return false;
        }
    }
    const Qnn_ErrorHandle_t e = m.rt->iface->contextCreateFromBinary(
        m.rt->backend, m.rt->device, nullptr, m.map, m.mapSize, &m.context, nullptr);
    if (e != QNN_SUCCESS) {
        err->set(kExitModel, "QnnContext_createFromBinary failed for " + path + " (error " +
                                 std::to_string(static_cast<long long>(e)) + ")");
        return false;
    }
    if (m.rt->iface->graphRetrieve(m.context, graphName.c_str(), &m.graph) != QNN_SUCCESS) {
        err->set(kExitModel, "QnnGraph_retrieve failed for graph " + graphName);
        return false;
    }
    return true;
}

bool Model::execute(const std::vector<const void*>& in, const std::vector<void*>& out,
                    Error* err) {
    ModelImpl& m = *impl_;
    if (in.size() != m.inProto.size() || out.size() != m.outProto.size()) {
        err->set(kExitInference, "tensor count mismatch");
        return false;
    }
    std::vector<Qnn_Tensor_t> ins = m.inProto;
    std::vector<Qnn_Tensor_t> outs = m.outProto;
    for (size_t i = 0; i < ins.size(); ++i)
        setClientBuf(&ins[i], const_cast<void*>(in[i]), static_cast<uint32_t>(m.inSpecs[i].bytes()));
    for (size_t i = 0; i < outs.size(); ++i)
        setClientBuf(&outs[i], out[i], static_cast<uint32_t>(m.outSpecs[i].bytes()));
    const Qnn_ErrorHandle_t e =
        m.rt->iface->graphExecute(m.graph, ins.data(), static_cast<uint32_t>(ins.size()),
                                  outs.data(), static_cast<uint32_t>(outs.size()), nullptr, nullptr);
    if (e != QNN_SUCCESS) {
        err->set(kExitInference, "QnnGraph_execute failed (error " +
                                     std::to_string(static_cast<long long>(e)) + ")");
        return false;
    }
    return true;
}

}  // namespace sdq
