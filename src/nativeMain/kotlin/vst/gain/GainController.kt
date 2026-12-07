@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.gain

import kotlinx.cinterop.COpaquePointer
import vst.sdk.*

/** One continuous linear-gain parameter, with no custom editor. */
public class GainController : IEditController {
    private var initialized = false
    private val schema = GainParameters.schema
    private var gain = GainParameters.gain.defaultNormalizedValue
    private var handler: IComponentHandler? = null

    override fun initialize(context: COpaquePointer?): VstResult {
        if (initialized) return VstResult.FALSE
        initialized = true
        return VstResult.OK
    }

    override fun terminate(): VstResult {
        handler = null
        initialized = false
        return VstResult.OK
    }

    override fun getParameterCount(): Int = schema.parameters.size
    override fun getParameterInfo(index: Int, info: Out<ParameterInfo?>): VstResult {
        if (index != 0) return VstResult.INVALID_ARGUMENT
        info.value = GainDefinition.parameter
        return VstResult.OK
    }

    override fun getParamNormalized(id: ParamId): Double = if (id == GainDefinition.parameterId) gain else 0.0
    override fun setParamNormalized(id: ParamId, value: Double): VstResult {
        if (id != GainDefinition.parameterId || !value.isFinite() || value !in 0.0..1.0)
            return VstResult.INVALID_ARGUMENT
        gain = value
        return VstResult.OK
    }

    override fun normalizedParamToPlain(id: ParamId, valueNormalized: Double): Double =
        if (id == GainDefinition.parameterId && valueNormalized.isFinite() && valueNormalized in 0.0..1.0)
            GainParameters.gain.mapping.toPlain(valueNormalized) else 0.0
    override fun plainParamToNormalized(id: ParamId, plainValue: Double): Double =
        if (id == GainDefinition.parameterId && plainValue.isFinite() && plainValue in 0.0..1.0)
            GainParameters.gain.mapping.toNormalized(plainValue) else 0.0

    override fun getParamStringByValue(id: ParamId, valueNormalized: Double, text: Out<String>): VstResult {
        if (id != GainDefinition.parameterId || !valueNormalized.isFinite() || valueNormalized !in 0.0..1.0)
            return VstResult.INVALID_ARGUMENT
        text.value = GainParameters.gain.mapping.format(valueNormalized)
        return VstResult.OK
    }

    override fun getParamValueByString(id: ParamId, text: String, valueNormalized: Out<Double>): VstResult {
        if (schema.find(id) == null) return VstResult.INVALID_ARGUMENT
        val value = GainParameters.gain.mapping.parse(text) ?: return VstResult.FALSE
        valueNormalized.value = value
        return VstResult.OK
    }

    override fun setComponentState(state: IBStream): VstResult {
        val value = Out(0.0)
        val result = GainState.read(state, value)
        if (result == VstResult.OK) gain = value.value
        return result
    }

    override fun setState(state: IBStream): VstResult = setComponentState(state)
    override fun getState(state: IBStream): VstResult = GainState.write(state, gain)
    override fun setComponentHandler(handler: IComponentHandler?): VstResult {
        this.handler = handler
        return VstResult.OK
    }
    override fun createView(name: String): COpaquePointer? = null
}
