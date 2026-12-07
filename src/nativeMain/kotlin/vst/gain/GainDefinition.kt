package vst.gain

import vst.sdk.*
import vst.adapter.toVstParameterInfo

/** Shared metadata only; mutable values belong to each component instance. */
public object GainDefinition {
    public val processorId: ClassId = ClassId("03AB7261820F4F1097F4DA0005173101")
    public val controllerId: ClassId = ClassId("03AB7261820F4F1097F4DA0005173102")
    public const val parameterId: UInt = GainParameters.GAIN
    public const val stereo: ULong = 3uL // SDK kSpeakerL | kSpeakerR.
    public val parameter: ParameterInfo = GainParameters.gain.toVstParameterInfo()
}
