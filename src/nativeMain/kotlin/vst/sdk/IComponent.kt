package vst.sdk

/** Processing-component contract corresponding to VST3 IComponent. */
public interface IComponent : IPluginBase {
    public fun getControllerClassId(classId: Out<ClassId?>): VstResult
    public fun setIoMode(mode: IoMode): VstResult
    public fun getBusCount(type: MediaType, direction: BusDirection): Int
    public fun getBusInfo(type: MediaType, direction: BusDirection, index: Int, info: Out<BusInfo?>): VstResult
    public fun getRoutingInfo(input: RoutingInfo, output: Out<RoutingInfo?>): VstResult

    /** Changes one bus's activation state; independent of component activation. */
    public fun activateBus(type: MediaType, direction: BusDirection, index: Int, state: Boolean): VstResult

    /** Activates or deactivates the component; this is not a bypass parameter. */
    public fun setActive(state: Boolean): VstResult

    /** May run while processing continues; coordinate access to mutable DSP state. */
    public fun setState(state: IBStream): VstResult
    public fun getState(state: IBStream): VstResult
}
