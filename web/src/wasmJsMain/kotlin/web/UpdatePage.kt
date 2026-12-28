@file:JsModule("./update.mjs")
@file:OptIn(ExperimentalWasmJsInterop::class)

package web

external fun pageVersion(): String

external fun findUpdate(onFound: (script: String, version: String) -> Unit, onFail: () -> Unit)

external fun reload(onFail: () -> Unit)
