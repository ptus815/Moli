package com.ljyh.mei.utils.encrypt

import korlibs.crypto.AES
import korlibs.crypto.Padding
import korlibs.crypto.md5
import korlibs.encoding.hex

private const val eapiKey = "e82ckenh8dichen8"
private val CHARS = "0123456789ABCDEF"


fun decryptEApiBytes(data: ByteArray): ByteArray =
    AES.decryptAesEcb(
        data = data,
        key = eapiKey.toByteArray(),
        padding = Padding.PKCS7Padding
    )

fun encryptEApi(
    url: String,
    data: String
): EApi {
    val message = "nobody" + url + "use" + data + "md5forencrypt"
    val digest: String = message.toByteArray().md5().hex
    return EApi(
        params = AES.encryptAesEcb(
            data = "$url-36cd479b6b5-$data-36cd479b6b5-$digest".toByteArray(),
            key = eapiKey.toByteArray(),
            padding = Padding.PKCS7Padding
        ).hex
    )
}

fun createRandomKey(length: Int = 16) = StringBuilder().apply {
    repeat(length) {
        append((('a'..'z') + ('A'..'Z') + ('0'..'9')).random())
    }
}.toString()


fun encryptId(id: String): String {
    val keyBytes = "3go8&$8*3*3h0k(2)2".toByteArray()
    val idBytes = id.toByteArray()

    val xored = ByteArray(idBytes.size)
    for (i in idBytes.indices) {
        xored[i] = (idBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte()
    }
    return xored.md5().base64.replace("/", "_").replace("+", "-")

}


fun generateRandomMac(): String {
    val parts = Array(6) { i ->
        val high = CHARS.random()
        val low = CHARS.random()
        "$high$low"
    }
    val firstByte = parts[0].toInt(16) and 0xFE
    parts[0] = firstByte.toString(16).uppercase().padStart(2, '0')

    return parts.joinToString(":")
}




data class EApi(
    val params: String,
)
