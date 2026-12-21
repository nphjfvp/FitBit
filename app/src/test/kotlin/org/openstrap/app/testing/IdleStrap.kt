package org.openstrap.app.testing

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.openstrap.app.device.ConnectionState
import org.openstrap.app.device.StrapController
import java.lang.reflect.Proxy

/** A strap that is never connected and does nothing: each flow stays empty, each command returns at once. */
fun idleStrap(): StrapController {
    val flows = mutableMapOf<String, Any>()
    return Proxy.newProxyInstance(StrapController::class.java.classLoader, arrayOf(StrapController::class.java)) { proxy, method, args ->
        when {
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "equals" -> proxy === args?.firstOrNull()
            method.name == "toString" -> "idle strap"
            method.returnType == java.lang.Boolean.TYPE -> false
            method.name == "getConnection" -> flows.getOrPut(method.name) { MutableStateFlow<ConnectionState>(ConnectionState.Disconnected) }
            StateFlow::class.java.isAssignableFrom(method.returnType) -> flows.getOrPut(method.name) { MutableStateFlow(emptyValue(method.genericReturnType)) }
            SharedFlow::class.java.isAssignableFrom(method.returnType) -> flows.getOrPut(method.name) { MutableSharedFlow<Any?>() }
            else -> Unit
        }
    } as StrapController
}

/** What a flow of [type] starts at: false, an empty list or null. */
private fun emptyValue(type: java.lang.reflect.Type): Any? =
    when ((type as? java.lang.reflect.ParameterizedType)?.actualTypeArguments?.firstOrNull()?.typeName?.substringBefore('<')) {
        "java.lang.Boolean" -> false
        "java.util.List" -> emptyList<Any>()
        else -> null
    }
