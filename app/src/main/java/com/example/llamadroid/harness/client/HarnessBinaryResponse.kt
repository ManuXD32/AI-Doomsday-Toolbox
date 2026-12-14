package com.example.llamadroid.harness.client

import java.util.Base64
import okhttp3.MultipartReader
import okhttp3.ResponseBody
import okio.Buffer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * DSH 0.2.2 returns a unary result holding `Uint8Array` values as `multipart/form-data`: a `metadata`
 * text field (the usual `server-response` envelope plus `attachments:[{path,codec:'bytes',part}]`) and one
 * `bytes-N` file part per attachment. Each placeholder `null` at `path` inside `result.value` is replaced
 * here by a standard Base64 string, so callers keep reading binary fields (`workspaceFiles/readBytes`
 * `data`) exactly as the alpha2 JSON form delivered them.
 */
internal fun parseBinaryRpcResponse(body: ResponseBody, expectedRpcId: String, maxBytes: Long): HarnessRpcResult {
    val boundary = body.contentType()?.parameter("boundary")
        ?: throw IllegalArgumentException("Harness multipart response has no boundary")
    var total = 0L
    var metadata: String? = null
    val files = HashMap<String, ByteArray>()
    MultipartReader(body.source(), boundary).use { reader ->
        while (true) {
            val part = reader.nextPart() ?: break
            val name = PART_NAME.find(part.headers["Content-Disposition"].orEmpty())?.groupValues?.get(1)
                ?: throw IllegalArgumentException("Harness multipart part has no name")
            val bytes = part.body.use { source ->
                val buffer = Buffer()
                while (true) {
                    val read = source.read(buffer, 64L * 1024L)
                    if (read < 0) break
                    total += read
                    require(total <= maxBytes) { "HARNESS_RESPONSE_TOO_LARGE" }
                }
                buffer.readByteArray()
            }
            if (name == "metadata") {
                require(metadata == null) { "Harness multipart metadata is duplicated" }
                metadata = String(bytes, Charsets.UTF_8)
            } else {
                require(files.put(name, bytes) == null) { "Harness multipart part is duplicated" }
            }
        }
    }
    val envelopeText = metadata ?: throw IllegalArgumentException("Harness multipart response has no metadata")
    val parsed = parseRpcResponse(envelopeText, expectedRpcId)
    val success = parsed as? HarnessRpcResult.Success ?: return parsed
    val envelope = HarnessJson.parseToJsonElement(envelopeText).jsonObject
    val attachments = envelope["attachments"]?.jsonArray
        ?: throw IllegalArgumentException("Harness multipart response has no attachments")
    var value: JsonElement = success.value
    for (attachment in attachments) {
        val row = attachment.jsonObject
        require(row["codec"]?.jsonPrimitive?.content == "bytes") { "Harness attachment codec is unsupported" }
        val partName = row["part"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Harness attachment part is unnamed")
        val bytes = files.remove(partName) ?: throw IllegalArgumentException("Harness attachment part is missing")
        val path = row["path"]?.jsonArray ?: throw IllegalArgumentException("Harness attachment has no path")
        value = replacePlaceholder(value, path, 0, JsonPrimitive(Base64.getEncoder().encodeToString(bytes)))
    }
    require(files.isEmpty()) { "Harness multipart response has unreferenced parts" }
    return HarnessRpcResult.Success(value)
}

private val PART_NAME = Regex("""name="([^"]*)"""")

private fun replacePlaceholder(node: JsonElement, path: JsonArray, index: Int, replacement: JsonElement): JsonElement {
    if (index == path.size) {
        require(node is JsonNull) { "Harness attachment placeholder is not null" }
        return replacement
    }
    val segment = path[index].jsonPrimitive
    return when (node) {
        is JsonObject -> {
            require(segment.isString && node.containsKey(segment.content)) { "Harness attachment path is invalid" }
            JsonObject(node + (segment.content to replacePlaceholder(node.getValue(segment.content), path, index + 1, replacement)))
        }
        is JsonArray -> {
            val at = segment.takeIf { !it.isString }?.intOrNull
            require(at != null && at in node.indices) { "Harness attachment path is invalid" }
            JsonArray(node.mapIndexed { i, child -> if (i == at) replacePlaceholder(child, path, index + 1, replacement) else child })
        }
        else -> throw IllegalArgumentException("Harness attachment path is invalid")
    }
}
