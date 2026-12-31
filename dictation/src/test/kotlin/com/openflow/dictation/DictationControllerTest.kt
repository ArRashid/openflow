package com.openflow.dictation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// ---------- fakes ----------

class FakeAudioFrameSource(var failStart: Boolean = false) : AudioFrameSource {
    override val sampleRate: Int = 16000
    var startCount = 0
    var closeCount = 0
    var closed = false

    override fun start(): Result<Unit> {
        startCount++
        closed = false
        return if (failStart) Result.failure(Exception("mic busy")) else Result.success(Unit)
    }

    override fun onFrame(frame: FloatArray): OfferResult {
        return OfferResult.Accepted
    }

    override fun close() {
        closed = true
        closeCount++
    }
}

class FakeSpeechSession(
    private val words: List<String> = emptyList(),
    failPushIndices: List<Int> = emptyList(),
) : SpeechSession {
    override var language: String = "en"
    var pushCount = 0
    var finishCount = 0
    var closeCount = 0
    private val pushesToFail = failPushIndices.toMutableList()
    var previewCallback: (SpeechPreview) -> Unit = {}

    override fun push(pcm: FloatArray): Result<Unit> {
        pushCount++
        if (pushCount in pushesToFail) return Result.failure(Exception("push failed"))
        previewCallback(SpeechPreview(listOf("hi"), listOf("there")))
        return Result.success(Unit)
    }

    override fun finish(): Result<List<String>> {
        finishCount++
        return Result.success(words)
    }

    override fun close() {
        closeCount++
    }
}

class FakeSpeechEngine(private val session: FakeSpeechSession,
                        private val failCreate: Boolean = false) : SpeechEngine {
    var createdCount = 0
    var closed = false

    override val isLoaded: Boolean = true

    override fun languages(): List<String> = listOf("en")

    override fun createSession(language: String, onPreview: (SpeechPreview) -> Unit): Result<SpeechSession> {
        createdCount++
        if (failCreate) return Result.failure(Exception("engine unavailable"))
        session.previewCallback = onPreview
        session.language = language
        return Result.success(session)
    }

    override fun close() {
        closed = true
    }
}

class FakePipeline(private val failClean: Boolean = false) : TextPipeline {
    var called = 0

    override fun clean(rawText: String): Result<String> {
        called++
        return if (failClean) Result.failure(Exception("clean failed")) else Result.success(rawText.trim())
    }
}

class FakePolisher(private val output: String = "", private val failPolish: Boolean = false) : Polisher {
    var called = 0

    override fun polish(text: String): Result<String> {
        called++
        return if (failPolish) Result.failure(Exception("polish failed")) else Result.success(output)
    }
}

class FakeTextSink(private val outcome: SinkResult = SinkResult.Inserted()) : TextSink {
    var inserted: MutableList<Pair<String, Int>> = mutableListOf()

    override fun insert(text: String, targetFieldId: Int): SinkResult {
        inserted.add(text to targetFieldId)
        return outcome
    }
}

// ---------- helpers ----------

private fun frame(n: Int = 1024) = FloatArray(n) { 0.2f }

private fun createController(
    words: List<String> = listOf("hello", "world"),
    failCreate: Boolean = false,
    failPushIndices: List<Int> = emptyList(),
    pipeline: FakePipeline = FakePipeline(),
    polisher: FakePolisher = FakePolisher(),
    sink: FakeTextSink = FakeTextSink(),
    failStart: Boolean = false,
    stateLog: MutableList<DictationState> = mutableListOf(),
): Triple<DictationController, FakeAudioFrameSource, FakeSpeechSession> {
    val session = FakeSpeechSession(words, failPushIndices)
    val engine = FakeSpeechEngine(session, failCreate)
    val source = FakeAudioFrameSource(failStart)
    val controller = DictationController(
        engine, source, pipeline, polisher, sink,
        onStateChange = { stateLog.add(it) },
        drainSync = true,
    )
    return Triple(controller, source, session)
}

// ---------- tests ----------

class DictationControllerTest {

    @Test
    fun startToIdleAndTransitionsThroughListening() {
        val states = mutableListOf<DictationState>()
        val (controller, source, _) = createController(stateLog = states)
        val result = controller.start(7, "en")
        assertTrue(result.isSuccess)
        assertEquals(DictationState.Listening("en", 7), controller.currentState)
        assertTrue(states[0] is DictationState.Preparing)
        assertTrue(states.last() is DictationState.Listening)
        assertEquals(1, source.startCount)
        controller.close()
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun startTwiceTypedFailure() {
        val (controller, _, _) = createController()
        assertTrue(controller.start(7, "en").isSuccess)
        assertTrue(controller.start(9, "en").isFailure)
        controller.close()
    }

    @Test
    fun engineRejectsSessionLeavesFailedWithTypedReason() {
        val (controller, _, _) = createController(failCreate = true)
        val result = controller.start(7, "en")
        assertTrue(result.isFailure)
        assertTrue(controller.currentState is DictationState.Failed)
        assertTrue((controller.currentState as DictationState.Failed).reason.contains("unavailable"))
    }

    @Test
    fun micFailLeavesFailedWithTypedReasonAndSessionReleased() {
        val (controller, _, session) = createController(failStart = true)
        val result = controller.start(7, "en")
        assertTrue(result.isFailure)
        assertTrue(controller.currentState is DictationState.Failed)
        assertEquals(1, session.closeCount)
    }

    @Test
    fun fullPipelineInsertsTextAndIdle() {
        val states = mutableListOf<DictationState>()
        val (controller, _, _) = createController(stateLog = states)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        val result = controller.stop()
        assertTrue(result.isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
        val classes = states.map { it::class.simpleName }
        assertTrue("Preparing" in classes)
        assertTrue("Listening" in classes)
        assertTrue("Finalizing" in classes)
        assertTrue("Processing" in classes)
        assertTrue("Inserting" in classes)
        assertTrue("Idle" in classes)
    }

    @Test
    fun onFramePushesAudioToSession() {
        val (controller, _, session) = createController()
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertEquals(1, session.pushCount)
        controller.stop()
    }

    @Test
    fun noSpeechTransitionsToIdle() {
        val (controller, _, _) = createController(words = emptyList())
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        val result = controller.stop()
        assertTrue(result.isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun polisherGetsCleanedText() {
        val polisher = FakePolisher(output = "polished")
        val sink = FakeTextSink()
        val (controller, _, _) = createController(polisher = polisher, sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        assertEquals(1, polisher.called)
        assertEquals("polished", sink.inserted.first().first)
        assertEquals(7, sink.inserted.first().second)
    }

    @Test
    fun polisherFailureFallsBackToCleaned() {
        val polisher = FakePolisher(failPolish = true)
        val sink = FakeTextSink()
        val (controller, _, _) = createController(polisher = polisher, sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        assertEquals(1, polisher.called)
        assertEquals("hello world", sink.inserted.first().first)
    }

    @Test
    fun pipelineFailureFallsBackToRaw() {
        val pipeline = FakePipeline(failClean = true)
        val sink = FakeTextSink()
        val (controller, _, _) = createController(pipeline = pipeline, sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        assertEquals("hello world", sink.inserted.first().first)
    }

    @Test
    fun sinkFailureLeavesFailedWithReasonThenDismissToIdle() {
        val sink = FakeTextSink(SinkResult.Failed("boom"))
        val (controller, _, _) = createController(sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isFailure)
        val state = controller.currentState
        assertTrue(state is DictationState.Failed)
        assertTrue((state as DictationState.Failed).reason.contains("boom"))
        assertTrue(controller.dismiss().isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun sinkHeldTextStaysInHeldState() {
        val sink = FakeTextSink(SinkResult.Held("kept"))
        val (controller, _, _) = createController(sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        val state = controller.currentState
        assertTrue(state is DictationState.Held)
        assertEquals("kept", (state as DictationState.Held).text)
        assertTrue(controller.dismiss().isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun cancelFromListeningLeavesIdleAndReleasesSource() {
        val (controller, source, _) = createController()
        assertTrue(controller.start(7, "en").isSuccess)
        assertTrue(controller.cancel().isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
        assertTrue(source.closed)
    }


    @Test
    fun cancelFromHeldFailsAndDismissWorks() {
        val sink = FakeTextSink(SinkResult.Held("kept"))
        val (controller, _, _) = createController(sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        assertTrue(controller.currentState is DictationState.Held)
        assertTrue(controller.cancel().isFailure)
        assertTrue(controller.dismiss().isSuccess)
    }

    @Test
    fun stopWhileIdleFailsTyped() {
        val (controller, _, _) = createController()
        assertTrue(controller.stop().isFailure)
    }

    @Test
    fun stopAfterFailureLeavesFailedState() {
        val (controller, _, _) = createController(failCreate = true)
        assertTrue(controller.start(7, "en").isFailure)
        assertTrue(controller.stop().isFailure)
    }

    @Test
    fun overflowEntersFailedWithTypedReasonAndMicReleased() {
        val (controller, source, session) = createController()
        assertTrue(controller.start(7, "en").isSuccess)
        // Offer a frame larger than the bounded buffer — guaranteed overflow on first frame.
        assertEquals(OfferResult.BufferFull, controller.onFrame(FloatArray(AudioBuffer.DEFAULT_CAPACITY_SAMPLES + 1) { 1f }))
        val state = controller.currentState
        assertTrue(state is DictationState.Failed)
        assertEquals("overflow: engine too slow", (state as DictationState.Failed).reason)
        assertTrue(source.closed)
        assertTrue(session.closeCount >= 1)
        assertTrue(controller.dismiss().isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun engineErrorInPushEntersFailed() {
        val (controller, _, session) = createController(failPushIndices = listOf(1))
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.BufferFull, controller.onFrame(frame()))
        val state = controller.currentState
        assertTrue(state is DictationState.Failed)
        assertTrue((state as DictationState.Failed).reason.contains("push"))
        assertTrue(session.closeCount >= 1)
    }

    @Test
    fun closeIsIdempotentAndTransitionsToIdle() {
        val (controller, _, _) = createController()
        assertTrue(controller.start(7, "en").isSuccess)
        controller.close()
        controller.close()
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun closeFromIdleIsSafeNoOp() {
        val (controller, _, _) = createController()
        controller.close()
        assertEquals(DictationState.Idle, controller.currentState)
    }

    @Test
    fun sinkNeverInsertsTwice() {
        val sink = FakeTextSink()
        val (controller, _, _) = createController(sink = sink)
        assertTrue(controller.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, controller.onFrame(frame()))
        assertTrue(controller.stop().isSuccess)
        assertEquals(1, sink.inserted.size)
    }

    @Test
    fun onPreviewIsInvokedSynchronouslyFromPush() {
        val previews = mutableListOf<SpeechPreview>()
        val session = FakeSpeechSession(listOf("hello"))
        val engine = FakeSpeechEngine(session)
        val sink = FakeTextSink()
        val c = DictationController(
            engine, FakeAudioFrameSource(), FakePipeline(), FakePolisher(), sink,
            drainSync = true,
            onPreview = { previews.add(it) },
        )
        assertTrue(c.start(7, "en").isSuccess)
        assertEquals(OfferResult.Accepted, c.onFrame(frame()))
        assertTrue(previews.isNotEmpty())
        assertTrue(c.stop().isSuccess)
    }

    @Test
    fun cancelWhileIdleFailsTyped() {
        val (controller, _, _) = createController()
        val thrown = try {
            controller.cancel().getOrThrow(); ""
        } catch (e: DictationError) {
            e.message ?: ""
        }
        assertTrue(thrown.contains("idle"))
    }

    @Test
    fun stateIsPreservedForFailedDismissPath() {
        val (controller, _, _) = createController(failCreate = true)
        assertTrue(controller.start(7, "en").isFailure)
        assertTrue(controller.dismiss().isSuccess)
        assertEquals(DictationState.Idle, controller.currentState)
    }
}
