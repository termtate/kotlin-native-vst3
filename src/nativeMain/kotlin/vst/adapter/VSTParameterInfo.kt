package vst.adapter

import vst.parameter.ParameterDefinition
import vst.sdk.ParameterInfo

/** Converts supported domain metadata to SDK flags; this version uses the root unit. */
public fun ParameterDefinition.toVstParameterInfo(): ParameterInfo = ParameterInfo(
    id, title, shortTitle, units, stepCount, defaultNormalizedValue, 0,
    (if (automatable) 1 else 0) or (if (readOnly) 2 else 0),
)
