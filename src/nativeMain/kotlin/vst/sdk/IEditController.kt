@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.sdk

import kotlinx.cinterop.COpaquePointer

/** Controller-side parameters and state, separate from audio-thread processor state. */
public interface IEditController : IPluginBase {
    /** Receives processor state to synchronize controller values. */
    public fun setComponentState(state: IBStream): VstResult
    public fun setState(state: IBStream): VstResult
    public fun getState(state: IBStream): VstResult
    public fun getParameterCount(): Int
    public fun getParameterInfo(index: Int, info: Out<ParameterInfo?>): VstResult
    public fun getParamStringByValue(id: ParamId, valueNormalized: Double, text: Out<String>): VstResult
    public fun getParamValueByString(id: ParamId, text: String, valueNormalized: Out<Double>): VstResult
    public fun normalizedParamToPlain(id: ParamId, valueNormalized: Double): Double
    public fun plainParamToNormalized(id: ParamId, plainValue: Double): Double
    public fun getParamNormalized(id: ParamId): Double

    /** Receives a host update; do not echo it back as a new user edit. */
    public fun setParamNormalized(id: ParamId, value: Double): VstResult
    public fun setComponentHandler(handler: IComponentHandler?): VstResult

    /** Return null without a GUI. Non-null must be a valid SDK IPlugView with transferred reference. */
    public fun createView(name: String): COpaquePointer?
}

/** Host callbacks for controller use on the UI thread. */
public interface IComponentHandler {
    public fun beginEdit(id: ParamId): VstResult
    public fun performEdit(id: ParamId, valueNormalized: Double): VstResult
    public fun endEdit(id: ParamId): VstResult

    /** Uses the SDK RestartFlags bit mask. */
    public fun restartComponent(flags: Int): VstResult
}
