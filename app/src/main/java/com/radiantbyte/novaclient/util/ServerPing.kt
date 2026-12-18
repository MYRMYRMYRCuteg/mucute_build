package com.radiantbyte.novaclient.util

import org.cloudburstmc.protocol.bedrock.BedrockPong
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Random

/**
 * 通过 RakNet UnconnectedPing 查询一个基岩版服务器的在线人数。
 * 返回 null 表示超时或不可达。
 */
object ServerPing {
    private const val ID_UNCONNECTED_PING = 0x01
    private const val ID_UNCONNECTED_PONG = 0x1C
    private const val MAGIC = byteArrayOf(
        0x00, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0xFE.toByte(), 0xFE.toByte(), 0xFE.toByte(), 0xFE.toByte(),
        0xFD.toByte(), 0xFD.toByte(), 0xFD.toByte(), 0xFD.toByte(),
        0x12, 0x34, 0x56, 0x78
    )

    data class PingResult(val playerCount: Int, val maxPlayerCount: Int, val motd: String)

    fun ping(host: String, port: Int, timeoutMs: Int = 2500): PingResult? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            socket.soTimeout = timeoutMs
            val address = InetAddress.getByName(host)

            val out = ByteArrayOutputStream()
            out.write(ID_UNCONNECTED_PING)
            val time = System.currentTimeMillis()
            out.write(byteArrayOf(
                (time ushr 56).toByte(), (time ushr 48).toByte(),
                (time ushr 40).toByte(), (time ushr 32).toByte(),
                (time ushr 24).toByte(), (time ushr 16).toByte(),
                (time ushr 8).toByte(), time.toByte()
            ))
            out.write(MAGIC)
            val guid = Random().nextLong()
            out.write(byteArrayOf(
                (guid ushr 56).toByte(), (guid ushr 48).toByte(), (guid ushr 40).toByte(), (guid ushr 32).toByte(),
                (guid ushr 24).toByte(), (guid ushr 16).toByte(), (guid ushr 8).toByte(), guid.toByte()
            ))
            val packetBytes = out.toByteArray()
            socket.send(DatagramPacket(packetBytes, packetBytes.size, address, port))

            val buf = ByteArray(2048)
            val response = DatagramPacket(buf, buf.size)
            socket.receive(response)

            val data = response.data
            val len = response.length
            if (len < 35 || data[0] != ID_UNCONNECTED_PONG.toByte()) return null
            // pong: 0x1C + 8 byte time + 8 byte serverGuid + 16 byte magic + 2 byte length + string
            val strLen = ((data[33].toInt() and 0xFF) shl 8) or (data[34].toInt() and 0xFF)
            val start = 35
            val end = minOf(start + strLen, len)
            if (end <= start) return null
            val pongStr = String(data, start, end - start, Charsets.UTF_8)

            // 去掉前导的 edition;motd;protocol;version;playerCount;max;...
            // BedrockPong.fromRakNet expects the semicolon string (without leading "MCPE;" separate? Actually it includes it)
            val pong = BedrockPong.fromRakNet(io.netty.buffer.Unpooled.wrappedBuffer(pongStr.toByteArray(Charsets.UTF_8)))
            PingResult(
                playerCount = pong.playerCount().coerceAtLeast(0),
                maxPlayerCount = pong.maximumPlayerCount().coerceAtLeast(0),
                motd = pong.motd() ?: ""
            )
        } catch (e: Exception) {
            null
        } finally {
            runCatching { socket?.close() }
        }
    }
}
