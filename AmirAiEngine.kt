package com.example.a13assistant

object AmirAiEngine {
    init { System.loadLibrary("amir_llama") }
    external fun nativeLoadModel(path: String): Boolean
    external fun nativeGenerate(prompt: String, maxTokens: Int): String
    external fun nativeUnloadModel()
}
