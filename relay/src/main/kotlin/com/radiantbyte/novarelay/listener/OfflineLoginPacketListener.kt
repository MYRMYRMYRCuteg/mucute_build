package com.radiantbyte.novarelay.listener

import com.radiantbyte.novarelay.NovaRelaySession
import com.radiantbyte.novarelay.util.AuthUtils
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType
import org.cloudburstmc.protocol.bedrock.data.auth.CertificateChainPayload
import org.cloudburstmc.protocol.bedrock.packet.*
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils
import org.cloudburstmc.protocol.bedrock.util.JsonUtils
import org.jose4j.json.JsonUtil
import org.jose4j.json.internal.json_simple.JSONObject
import org.jose4j.jws.JsonWebSignature
import java.security.KeyPair

/**
 * 离线（第三方 / 网易 Cookie）登录监听器。
 * 不依赖微软账号：从客户端登录包中取出身份链，用本地生成的密钥对重新签发，
 * 原样转发到目标服务器。网易模式下由服务端 Cookie 决定真实身份。
 */
@Suppress("MemberVisibilityCanBePrivate")
class OfflineLoginPacketListener(
    val novaRelaySession: NovaRelaySession,
    private val keyPair: KeyPair = EncryptionUtils.createKeyPair()
) : NovaRelayPacketListener {

    private var chain: List<String> = emptyList()
    private var extraData: JSONObject? = null
    private var skinData: JSONObject? = null

    override fun beforeClientBound(packet: BedrockPacket): Boolean {
        if (packet is LoginPacket) {
            try {
                val payload = packet.authPayload
                val clientChain = if (payload is CertificateChainPayload) payload.chain else emptyList()
                chain = clientChain
                val validation = EncryptionUtils.validateChain(clientChain)
                extraData = JSONObject(JsonUtils.childAsType(validation.rawIdentityClaims(), "extraData", Map::class.java))
                println("Handle offline login data")
                val jws = JsonWebSignature()
                jws.compactSerialization = packet.clientJwt
                skinData = JSONObject(JsonUtil.parseJson(jws.unverifiedPayload))
                connectServer()
            } catch (e: Exception) {
                e.printStackTrace()
                novaRelaySession.server.disconnect("Failed to process offline login: ${e.message}")
                return true
            }
            return true
        }
        return false
    }

    override fun beforeServerBound(packet: BedrockPacket): Boolean {
        if (packet is NetworkSettingsPacket) {
            val threshold = packet.compressionThreshold
            if (threshold > 0) {
                novaRelaySession.client?.setCompression(packet.compressionAlgorithm)
            } else {
                novaRelaySession.client?.setCompression(PacketCompressionAlgorithm.NONE)
            }
            try {
                val newChain = AuthUtils.fetchOfflineChain(keyPair, extraData!!, chain)
                val newSkin = AuthUtils.fetchOfflineSkinData(keyPair, skinData!!)
                val loginPacket = LoginPacket()
                loginPacket.protocolVersion = novaRelaySession.server.codec.protocolVersion
                loginPacket.authPayload = CertificateChainPayload(newChain, AuthType.FULL)
                loginPacket.clientJwt = newSkin
                novaRelaySession.serverBoundImmediately(loginPacket)
                println("Login success (offline/netease)")
            } catch (e: Throwable) {
                e.printStackTrace()
                val kick = DisconnectPacket()
                runCatching { kick.kickMessage = "Login failed: ${e.message}" }
                novaRelaySession.clientBound(kick)
                return true
            }
            return true
        }
        if (packet is ServerToClientHandshakePacket) {
            try {
                val parts = packet.jwt.split(".")
                if (parts.size != 3) throw Exception("Invalid JWT format")
                val headerJson = String(java.util.Base64.getUrlDecoder().decode(parts[0]))
                val payloadJson = String(java.util.Base64.getUrlDecoder().decode(parts[1]))
                val header = JSONObject(JsonUtil.parseJson(headerJson))
                val payload = JSONObject(JsonUtil.parseJson(payloadJson))
                val x5u = header["x5u"] as? String ?: throw Exception("Missing x5u in header")
                val serverKey = EncryptionUtils.parseKey(x5u)
                val saltString = payload["salt"] as? String ?: throw Exception("Missing salt in payload")
                val salt = java.util.Base64.getDecoder().decode(saltString)
                val key = EncryptionUtils.getSecretKey(keyPair.private, serverKey, salt)
                novaRelaySession.client?.enableEncryption(key)
                novaRelaySession.serverBoundImmediately(ClientToServerHandshakePacket())
            } catch (e: Exception) {
                e.printStackTrace()
                novaRelaySession.server.disconnect("Handshake failed: ${e.message}")
            }
            return true
        }
        return false
    }

    private fun connectServer() {
        try {
            novaRelaySession.novaRelay.connectToServer {
                try {
                    val packet = RequestNetworkSettingsPacket()
                    packet.protocolVersion = novaRelaySession.server.codec.protocolVersion
                    novaRelaySession.serverBoundImmediately(packet)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            novaRelaySession.server.disconnect("Failed to connect to server: ${e.message}")
        }
    }
}
