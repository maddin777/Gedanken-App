package de.martin.gedanken.speech

/** Attrappe: Der Test spielt den Erkenner. */
class FakeSpeech : SpeechInput {
    var starts = 0
    var stops = 0
    var active = false
    lateinit var emit: (SpeechEvent) -> Unit
    lateinit var modelResult: (ModelLoad) -> Unit

    override fun start(onEvent: (SpeechEvent) -> Unit) {
        starts++
        active = true
        emit = onEvent
    }

    override fun stop() {
        stops++
    }

    override fun cancel() {
        active = false
    }

    override fun loadModel(onResult: (ModelLoad) -> Unit) {
        modelResult = onResult
    }
}
