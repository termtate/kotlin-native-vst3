package vst.parameter

import kotlin.test.*
import vst.adapter.toVstParameterInfo
import vst.gain.*
import vst.sdk.Out
import vst.sdk.ParameterInfo
import vst.sdk.VstResult

class ParameterSchemaTest {
    private val mapping = LinearParameterMapping(-60.0, 12.0)
    private fun definition(id: UInt) = ParameterDefinition(id, "Level", mapping)

    @Test
    fun preservesOrderAndOwnsInputSnapshot() {
        val first = definition(20u)
        val second = definition(10u)
        val input = mutableListOf(first, second)
        val schema = ParameterSchema(input)
        input.clear()
        assertEquals(listOf(first, second), schema.parameters)
        assertSame(first, schema.find(20u))
        assertNull(schema.find(99u))
        assertNull(ParameterSchema(emptyList()).find(20u))
    }

    @Test
    fun rejectsInvalidDeclarations() {
        val valid = definition(1u)
        assertFailsWith<IllegalArgumentException> { ParameterSchema(listOf(valid, valid.copy(title = "Other"))) }
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.1)) {
            assertFailsWith<IllegalArgumentException> { valid.copy(defaultNormalizedValue = value) }
        }
        assertFailsWith<IllegalArgumentException> { valid.copy(stepCount = -1) }
        assertFailsWith<IllegalArgumentException> { valid.copy(title = " ") }
        assertFailsWith<IllegalArgumentException> { valid.copy(readOnly = true) }
        assertEquals(2, valid.copy(readOnly = true, automatable = false).toVstParameterInfo().flags)
    }

    @Test
    fun linearMappingRoundTripsAndRejectsInvalidValues() {
        assertEquals(-60.0, mapping.toPlain(0.0))
        assertEquals(12.0, mapping.toPlain(1.0))
        assertEquals(-24.0, mapping.toPlain(0.5))
        for (value in listOf(0.0, 0.25, 0.5, 1.0)) {
            assertEquals(value, mapping.toNormalized(mapping.toPlain(value)), 1e-12)
            assertEquals(value, mapping.parse(mapping.format(value))!!, 1e-12)
        }
        assertEquals(0.5, mapping.parse(" -24 "))
        for (text in listOf("NaN", "Infinity", "13", "-61", "abc", "")) assertNull(mapping.parse(text))
        assertFailsWith<IllegalArgumentException> { mapping.toPlain(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { mapping.toPlain(1.1) }
        assertFailsWith<IllegalArgumentException> { mapping.toNormalized(-61.0) }
        assertFailsWith<IllegalArgumentException> { LinearParameterMapping(1.0, 1.0) }
        assertFailsWith<IllegalArgumentException> { LinearParameterMapping(1.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { LinearParameterMapping(-Double.MAX_VALUE, Double.MAX_VALUE) }
    }

    @Test
    fun gainUsesSharedDefinitionWithIndependentControllerValues() {
        val first = GainController()
        val second = GainController()
        val info = Out<ParameterInfo?>(null)
        assertEquals(VstResult.OK, first.getParameterInfo(0, info))
        assertEquals(GainParameters.gain.toVstParameterInfo(), info.value)
        assertEquals(100u, info.value!!.id)
        assertEquals(1, info.value!!.flags)
        assertEquals(GainParameters.schema.parameters.size, first.getParameterCount())
        first.setParamNormalized(GainParameters.GAIN, 0.25)
        assertEquals(0.25, first.getParamNormalized(GainParameters.GAIN))
        assertEquals(GainParameters.gain.defaultNormalizedValue, second.getParamNormalized(GainParameters.GAIN))
        val text = Out("")
        assertEquals(VstResult.OK, first.getParamStringByValue(GainParameters.GAIN, 0.5, text))
        val parsed = Out(0.0)
        assertEquals(VstResult.OK, first.getParamValueByString(GainParameters.GAIN, text.value, parsed))
        assertEquals(0.5, parsed.value)
        assertEquals(VstResult.FALSE, first.getParamValueByString(GainParameters.GAIN, "NaN", parsed))
        assertEquals(0.5, parsed.value)
    }
}
