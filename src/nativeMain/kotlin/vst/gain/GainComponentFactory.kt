package vst.gain

/** Each component owns independent managed parameter state. */
public object GainComponentFactory {
    public fun create(): GainComponent = GainComponent()
}
