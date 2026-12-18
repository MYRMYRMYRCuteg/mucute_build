package com.radiantbyte.novarelay.util

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.radiantbyte.novarelay.address.NovaAddress
import net.raphimc.minecraftauth.bedrock.BedrockAuthManager
import org.jose4j.json.internal.json_simple.JSONObject
import org.jose4j.jws.JsonWebSignature
import org.jose4j.jwt.JwtClaims
import org.jose4j.jwt.NumericDate
import org.jose4j.jwt.consumer.JwtConsumerBuilder
import org.jose4j.jwx.HeaderParameterNames
import java.security.KeyFactory
import java.security.KeyPair
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Suppress("SpellCheckingInspection")
object AuthUtils {

    private const val MOJANG_PUBLIC_KEY =
        "MHYwEAYHKoZIzj0CAQYFK4EEACIDYgAECRXueJeTDqNRRgJi/vlRufByu/2G0i2Ebt6YMar5QX/R0DIIyrJMcUpruK4QveTfJSTp3Shlq4Gk34cD/4GUWwkv0DVuzeuB+tXija7HBxii03NHDbPAD0AKnLr2wdAp"

    private var mojangPublicKey = fetchMojangPublicKey()

    val gson: Gson = GsonBuilder()
        .setPrettyPrinting()
        .create()


    /**
     * 离线/网易登录：用本地密钥对自签一份身份链。
     * chain 为客户端原始链，本方法丢弃其最后一项（客户端自签项）后接上自己签的。
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun fetchOfflineChain(
        keyPair: KeyPair,
        extraData: JSONObject,
        chain: List<String>
    ): List<String> {
        val publicBase64Key = Base64.encode(keyPair.public.encoded)
        val now = System.currentTimeMillis()
        val notBefore = Date(now - TimeUnit.SECONDS.toMillis(1))
        val expiration = Date(now + TimeUnit.DAYS.toMillis(1))

        val claimsSet = JwtClaims()
        claimsSet.setNotBefore(NumericDate.fromMilliseconds(notBefore.time))
        claimsSet.setExpirationTime(NumericDate.fromMilliseconds(expiration.time))
        claimsSet.setIssuedAt(NumericDate.fromMilliseconds(expiration.time))
        claimsSet.setIssuer("self")
        claimsSet.setClaim("certificateAuthority", true)
        claimsSet.setClaim("extraData", extraData)
        claimsSet.setClaim("identityPublicKey", publicBase64Key)

        val jws = JsonWebSignature()
        jws.payload = claimsSet.toJson()
        jws.key = keyPair.private
        jws.algorithmHeaderValue = "ES384"
        jws.setHeader(HeaderParameterNames.X509_URL, publicBase64Key)

        val selfSignedJwt = jws.compactSerialization
        return buildList {
            addAll(chain.dropLast(1))
            add(selfSignedJwt)
        }
    }

    /** 离线/网易登录：用本地密钥对签 skinData。 */
    @OptIn(ExperimentalEncodingApi::class)
    fun fetchOfflineSkinData(keyPair: KeyPair, skinData: JSONObject): String {
        val publicKeyBase64 = Base64.encode(keyPair.public.encoded)
        val jws = JsonWebSignature()
        jws.algorithmHeaderValue = "ES384"
        jws.setHeader(HeaderParameterNames.X509_URL, publicKeyBase64)
        jws.payload = skinData.toJSONString()
        jws.key = keyPair.private
        return jws.compactSerialization
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun fetchOnlineChain(authManager: BedrockAuthManager): List<String> {
        val certChain = authManager.minecraftCertificateChain.upToDate
        val sessionKeyPair = authManager.sessionKeyPair
        
        val publicBase64Key = Base64.encode(sessionKeyPair.public.encoded)
        val consumer = JwtConsumerBuilder()
            .setAllowedClockSkewInSeconds(60)
            .setVerificationKey(mojangPublicKey)
            .build()

        val mojangJws = consumer.process(certChain.mojangJwt).joseObjects[0] as JsonWebSignature

        val claimsSet = JwtClaims()
        claimsSet.setClaim("certificateAuthority", true)
        claimsSet.setClaim("identityPublicKey", mojangJws.getHeader("x5u"))
        claimsSet.setExpirationTimeMinutesInTheFuture((2 * 24 * 60).toFloat()) // 2 days
        claimsSet.setNotBeforeMinutesInThePast(1f)

        val selfSignedJws = JsonWebSignature()
        selfSignedJws.payload = claimsSet.toJson()
        selfSignedJws.key = sessionKeyPair.private
        selfSignedJws.algorithmHeaderValue = "ES384"
        selfSignedJws.setHeader(HeaderParameterNames.X509_URL, publicBase64Key)

        val selfSignedJwt = selfSignedJws.compactSerialization

        return listOf(selfSignedJwt, certChain.mojangJwt, certChain.identityJwt)
    }

    @OptIn(ExperimentalEncodingApi::class, ExperimentalUuidApi::class)
    fun fetchOnlineSkinData(
        authManager: BedrockAuthManager,
        skinData: JSONObject,
        remoteAddress: NovaAddress
    ): String {
        val certChain = authManager.minecraftCertificateChain.upToDate
        val playFabToken = authManager.playFabToken.upToDate
        val sessionKeyPair = authManager.sessionKeyPair
        
        val publicKeyBase64 = Base64.encode(sessionKeyPair.public.encoded)

        val overridedData = HashMap<String, Any>()
        overridedData["PlayFabId"] = playFabToken.playFabId.lowercase(Locale.ROOT)
        overridedData["DeviceId"] = Uuid.random().toString()
        overridedData["DeviceOS"] = 1
        overridedData["ThirdPartyName"] = certChain.identityDisplayName
        overridedData["ServerAddress"] = "${remoteAddress.hostName}:${remoteAddress.port}"

        skinData.putAll(overridedData)

        val jws = JsonWebSignature()
        jws.algorithmHeaderValue = "ES384"
        jws.setHeader(HeaderParameterNames.X509_URL, publicKeyBase64)
        jws.payload = skinData.toJSONString()
        jws.key = sessionKeyPair.private

        return jws.compactSerialization
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun fetchMojangPublicKey(): ECPublicKey {
        return KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.decode(MOJANG_PUBLIC_KEY))) as ECPublicKey
    }

}
