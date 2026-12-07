package vst.gain

import vst.parameter.LinearParameterMapping
import vst.parameter.ParameterDefinition
import vst.parameter.ParameterSchema

/** Shared definitions only; controller and processor own separate parameter values. */
public object GainParameters {
    public const val GAIN: UInt = 100u
    public val gain: ParameterDefinition = ParameterDefinition(
        id = GAIN,
        title = "Gain",
        mapping = LinearParameterMapping(),
        defaultNormalizedValue = 1.0,
    )
    public val schema: ParameterSchema = ParameterSchema(listOf(gain))
}
