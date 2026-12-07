package vst.parameter

public typealias ParameterId = UInt

/** Immutable parameter metadata. Keep IDs stable across versions and store current values separately. */
public data class ParameterDefinition(
    public val id: ParameterId,
    public val title: String,
    public val mapping: ParameterMapping,
    public val shortTitle: String = title,
    public val units: String = "",
    public val defaultNormalizedValue: Double = 0.0,
    /** Zero means continuous; positive values describe the number of intervals, not choices. */
    public val stepCount: Int = 0,
    public val automatable: Boolean = true,
    public val readOnly: Boolean = false,
) {
    init {
        require(title.isNotBlank()) { "Parameter title must not be blank" }
        require(defaultNormalizedValue.isFinite() && defaultNormalizedValue in 0.0..1.0) {
            "Default value must be finite and normalized"
        }
        require(stepCount >= 0) { "Step count must not be negative" }
        require(!readOnly || !automatable) { "Read-only parameters cannot be automated" }
    }
}

/** Ordered declarations with an ID index. Construction copies the input and rejects duplicate IDs. */
public class ParameterSchema(parameters: List<ParameterDefinition>) {
    private val entries: Array<ParameterDefinition> = parameters.toTypedArray()
    public val parameters: List<ParameterDefinition> = object : AbstractList<ParameterDefinition>() {
        override val size: Int get() = entries.size
        override fun get(index: Int): ParameterDefinition = entries[index]
    }
    private val byId: Map<ParameterId, ParameterDefinition>

    init {
        val index = HashMap<ParameterId, ParameterDefinition>(entries.size)
        for (parameter in entries) {
            require(index.put(parameter.id, parameter) == null) { "Duplicate parameter ID: ${parameter.id}" }
        }
        byId = index
    }

    public fun find(id: ParameterId): ParameterDefinition? = byId[id]
}
