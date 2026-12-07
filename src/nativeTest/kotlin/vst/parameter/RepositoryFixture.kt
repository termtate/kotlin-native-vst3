package vst.parameter

import vst.component.ValidatedParameterChanges

/** Test-only owner for exercising cursor arithmetic independently of the managed component. */
internal class RepositoryFixture(val definition: ParameterDefinition) {
    var value: Double = definition.defaultNormalizedValue
        set(value) { require(value.isFinite() && value in 0.0..1.0); field = value }
    fun cursor(strategy: ParameterInterpolation = if (definition.stepCount == 0)
        ParameterInterpolation.LINEAR else ParameterInterpolation.HOLD) = FixtureCursor(this, strategy)
}
internal class FixtureCursor(private val owner: RepositoryFixture, val interpolation: ParameterInterpolation) {
    private val cursor = ParameterAutomationCursor(owner.definition, interpolation)
    fun beginBlock(changes: ValidatedParameterChanges, frames: Int) = cursor.beginBlock(changes, frames, owner.value)
    fun normalizedAt(frame: Int) = cursor.normalizedAt(frame)
    fun plainAt(frame: Int) = cursor.plainAt(frame)
    fun endBlock() { owner.value = cursor.endBlock() }
}
internal fun ValidatedParameterChanges.bind(cursor: FixtureCursor, frames: Int) = cursor.beginBlock(this, frames)
