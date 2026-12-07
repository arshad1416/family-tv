package app.familytv.portal

import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter

/**
 * Reads a switch only from a JSON `true` or `false`. Gson's own reading also takes the text "true" (and "TRUE") as a
 * boolean; for the switches that turn something on ([DeviceConfig.paired], [DeviceConfig.plus]) any other kind of value, a
 * string, a number, a list or null, reads as absent instead, which is off.
 */
class StrictBoolean : TypeAdapter<Boolean?>() {
    override fun write(out: JsonWriter, value: Boolean?) {
        if (value == null) out.nullValue() else out.value(value)
    }

    override fun read(reader: JsonReader): Boolean? =
        if (reader.peek() == JsonToken.BOOLEAN) reader.nextBoolean() else { reader.skipValue(); null }
}
