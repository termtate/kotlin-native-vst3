package vst.sdk

/** VST3 processing contract; implement alongside IComponent on the processing component. */
public interface IAudioProcessor {
    public fun setBusArrangements(inputs: List<SpeakerArrangement>, outputs: List<SpeakerArrangement>): VstResult
    public fun getBusArrangement(direction: BusDirection, index: Int, arrangement: Out<SpeakerArrangement>): VstResult
    public fun canProcessSampleSize(size: SampleSize): VstResult

    /** Reports algorithmic latency in samples. */
    public fun getLatencySamples(): UInt

    /** Called while inactive; allocate resources for the supplied maximum block size here. */
    public fun setupProcessing(setup: ProcessSetup): VstResult

    /** Starts or ends a processing phase. May run on the audio thread; avoid allocation. */
    public fun setProcessing(state: Boolean): VstResult

    /** Borrows host buffers for this call. Zero-sample calls may carry parameter updates. */
    public fun process(data: ProcessData): VstResult

    /** Returns tail length in samples: 0 means no tail, UInt.MAX_VALUE means infinite. */
    public fun getTailSamples(): UInt
}
