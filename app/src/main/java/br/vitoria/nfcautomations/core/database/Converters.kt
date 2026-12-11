package br.vitoria.nfcautomations.core.database

import androidx.room.TypeConverter
import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.core.model.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    prettyPrint = false
}

class Converters {
    @TypeConverter fun flowToJson(f: Flow): String = AppJson.encodeToString(Flow.serializer(), f)
    @TypeConverter fun jsonToFlow(s: String): Flow = runCatching { AppJson.decodeFromString(Flow.serializer(), s) }.getOrDefault(Flow())

    @TypeConverter fun condToJson(c: Condition?): String? = c?.let { AppJson.encodeToString(Condition.serializer(), it) }
    @TypeConverter fun jsonToCond(s: String?): Condition? = s?.let { runCatching { AppJson.decodeFromString(Condition.serializer(), it) }.getOrNull() }

    private val mapSer = MapSerializer(String.serializer(), String.serializer())
    @TypeConverter fun mapToJson(m: Map<String, String>): String = AppJson.encodeToString(mapSer, m)
    @TypeConverter fun jsonToMap(s: String): Map<String, String> = runCatching { AppJson.decodeFromString(mapSer, s) }.getOrDefault(emptyMap())

    private val routesSer = ListSerializer(WebRoute.serializer())
    @TypeConverter fun routesToJson(l: List<WebRoute>): String = AppJson.encodeToString(routesSer, l)
    @TypeConverter fun jsonToRoutes(s: String): List<WebRoute> = runCatching { AppJson.decodeFromString(routesSer, s) }.getOrDefault(emptyList())

    private val cmdSer = ListSerializer(WebCommand.serializer())
    @TypeConverter fun cmdsToJson(l: List<WebCommand>): String = AppJson.encodeToString(cmdSer, l)
    @TypeConverter fun jsonToCmds(s: String): List<WebCommand> = runCatching { AppJson.decodeFromString(cmdSer, s) }.getOrDefault(emptyList())
}

