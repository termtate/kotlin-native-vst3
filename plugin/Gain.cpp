#define NOMINMAX
#include <windows.h>
#include <algorithm>
#include <cmath>
#include <string>
#include "gaincore_api.h"
#include "public.sdk/source/vst/vstaudioeffect.h"
#include "public.sdk/source/vst/vsteditcontroller.h"
#include "public.sdk/source/main/pluginfactory.h"
#include "base/source/fstreamer.h"
#include "pluginterfaces/vst/ivstparameterchanges.h"

using namespace Steinberg;
using namespace Steinberg::Vst;
static const FUID processorId(0x03AB7261,0x820F4F10,0x97F4DA00,0x05173101);
static const FUID controllerId(0x03AB7261,0x820F4F10,0x97F4DA00,0x05173102);
static constexpr ParamID gainId = 0;
static int moduleAnchor;

class Gain final : public AudioEffect {
    gaincore_ExportedSymbols* api = nullptr;
    double gain = 1.0;
public:
    Gain() { setControllerClass(controllerId); }
    static FUnknown* create(void*) { return static_cast<IAudioProcessor*>(new Gain); }
    tresult PLUGIN_API initialize(FUnknown* context) override {
        auto result = AudioEffect::initialize(context);
        if (result != kResultOk) return result;
        addAudioInput(STR16("Input"), SpeakerArr::kStereo);
        addAudioOutput(STR16("Output"), SpeakerArr::kStereo);
        HMODULE self = nullptr;
        if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            reinterpret_cast<LPCWSTR>(&moduleAnchor), &self)) return kResultFalse;
        wchar_t path[32768];
        auto length = GetModuleFileNameW(self, path, 32768);
        if (!length || length >= 32768) return kResultFalse;
        std::wstring dll(path, length);
        dll.resize(dll.find_last_of(L"\\/") + 1);
        dll += L"gaincore.dll";
        // Keep the Kotlin runtime loaded for host lifetime (including its GC threads).
        HMODULE core = GetModuleHandleW(dll.c_str());
        if (!core) core = LoadLibraryExW(dll.c_str(), nullptr, LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_DEFAULT_DIRS);
        if (!core) return kResultFalse;
        auto symbols = reinterpret_cast<decltype(&gaincore_symbols)>(GetProcAddress(core, "gaincore_symbols"));
        if (!symbols) return kResultFalse;
        api = symbols();
        float warmup = 0;
        api->kotlin.root.processGain(&warmup, &warmup, 1, 1.f);
        return kResultOk;
    }
    tresult PLUGIN_API setBusArrangements(SpeakerArrangement* in, int32 ni, SpeakerArrangement* out, int32 no) override {
        if (ni != 1 || no != 1 || in[0] != SpeakerArr::kStereo || out[0] != SpeakerArr::kStereo) return kResultFalse;
        return AudioEffect::setBusArrangements(in, ni, out, no);
    }
    tresult PLUGIN_API canProcessSampleSize(int32 size) override { return size == kSample32 ? kResultTrue : kResultFalse; }
    tresult PLUGIN_API process(ProcessData& data) override {
        // Minimal block-rate automation: use the last value of this block.
        if (auto changes = data.inputParameterChanges) {
            for (int32 i=0; i<changes->getParameterCount(); ++i) {
                auto q = changes->getParameterData(i);
                if (q && q->getParameterId() == gainId && q->getPointCount()>0) {
                    int32 offset; double value;
                    if (q->getPoint(q->getPointCount()-1, offset, value)==kResultTrue && std::isfinite(value)) gain=std::clamp(value,0.0,1.0);
                }
            }
        }
        if (data.numSamples <= 0 || data.numInputs == 0 || data.numOutputs == 0) return kResultOk;
        if (!api || data.symbolicSampleSize != kSample32) return kResultFalse;
        auto& in = data.inputs[0]; auto& out = data.outputs[0];
        if (in.numChannels != 2 || out.numChannels != 2) return kResultFalse;
        out.silenceFlags = 0;
        for (int c=0;c<2;++c) {
            if ((in.silenceFlags & (1ULL<<c)) || gain == 0) {
                std::fill_n(out.channelBuffers32[c],data.numSamples,0.f);
                out.silenceFlags |= 1ULL<<c;
            } else api->kotlin.root.processGain(in.channelBuffers32[c],out.channelBuffers32[c],data.numSamples,static_cast<float>(gain));
        }
        return kResultOk;
    }
    tresult PLUGIN_API setState(IBStream* stream) override {
        IBStreamer reader(stream,kLittleEndian); double value;
        if (!reader.readDouble(value) || !std::isfinite(value)) return kResultFalse;
        gain=std::clamp(value,0.0,1.0); return kResultOk;
    }
    tresult PLUGIN_API getState(IBStream* stream) override {
        IBStreamer writer(stream,kLittleEndian); return writer.writeDouble(gain) ? kResultOk : kResultFalse;
    }
};
class Controller final : public EditController {
public:
    static FUnknown* create(void*) { return static_cast<IEditController*>(new Controller); }
    tresult PLUGIN_API initialize(FUnknown* context) override {
        auto result=EditController::initialize(context);
        if (result!=kResultOk) return result;
        parameters.addParameter(STR16("Gain"),STR16(""),0,1.0,ParameterInfo::kCanAutomate,gainId);
        return kResultOk;
    }
    tresult PLUGIN_API setComponentState(IBStream* stream) override {
        IBStreamer reader(stream,kLittleEndian); double value;
        if (!reader.readDouble(value) || !std::isfinite(value)) return kResultFalse;
        return setParamNormalized(gainId,std::clamp(value,0.0,1.0));
    }
};
bool InitModule() { return true; }
bool DeinitModule() { return true; }
BEGIN_FACTORY_DEF("Learning", "", "")
DEF_CLASS2(INLINE_UID_FROM_FUID(processorId),PClassInfo::kManyInstances,kVstAudioEffectClass,"Kotlin Gain",0,"Fx", "0.1.0",kVstVersionString,Gain::create)
DEF_CLASS2(INLINE_UID_FROM_FUID(controllerId),PClassInfo::kManyInstances,kVstComponentControllerClass,"Kotlin Gain Controller",0,"", "0.1.0",kVstVersionString,Controller::create)
END_FACTORY