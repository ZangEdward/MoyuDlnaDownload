package com.moyu.dlna.dlna

import com.moyu.dlna.util.FileUtils.xmlEscape
import com.moyu.dlna.util.FileUtils.xmlUnescape

object DlnaXml {

    private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val RENDER = "urn:schemas-upnp-org:service:RenderingControl:1"
    private const val CONN = "urn:schemas-upnp-org:service:ConnectionManager:1"

    fun deviceDescription(ip: String, port: Int, uuid: String, name: String): String = """
<?xml version="1.0" encoding="UTF-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <URLBase>http://$ip:$port</URLBase>
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
    <friendlyName>${xmlEscape(name)}</friendlyName>
    <manufacturer>Moyu</manufacturer>
    <modelDescription>DLNA 接收端 / 视频下载助手</modelDescription>
    <modelName>Moyu Download Assistant</modelName>
    <modelNumber>1.0</modelNumber>
    <UDN>$uuid</UDN>
    <dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>
    <serviceList>
      <service>
        <serviceType>$AVT</serviceType>
        <serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
        <SCPDURL>/AVTransport/scpd.xml</SCPDURL>
        <controlURL>/AVTransport/control.xml</controlURL>
        <eventSubURL>/AVTransport/event.xml</eventSubURL>
      </service>
      <service>
        <serviceType>$CONN</serviceType>
        <serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>
        <SCPDURL>/ConnectionManager/scpd.xml</SCPDURL>
        <controlURL>/ConnectionManager/control.xml</controlURL>
        <eventSubURL>/ConnectionManager/event.xml</eventSubURL>
      </service>
      <service>
        <serviceType>$RENDER</serviceType>
        <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
        <SCPDURL>/RenderingControl/scpd.xml</SCPDURL>
        <controlURL>/RenderingControl/control.xml</controlURL>
        <eventSubURL>/RenderingControl/event.xml</eventSubURL>
      </service>
    </serviceList>
  </device>
</root>
""".trimIndent()

    /** 解析 SOAPAction: "urn:...:AVTransport:1#SetAVTransportURI" */
    fun parseSoapAction(header: String?): Pair<String, String>? {
        if (header.isNullOrBlank()) return null
        val raw = header.trim().trim('"')
        val index = raw.lastIndexOf('#')
        if (index < 0) return null
        return raw.substring(0, index) to raw.substring(index + 1)
    }

    fun soapResponse(service: String, action: String, inner: String = ""): String = """
<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body><u:${action}Response xmlns:u="$service">$inner</u:${action}Response></s:Body>
</s:Envelope>
""".trimIndent()

    fun actionResponse(
        service: String,
        action: String,
        currentUri: String = "",
        metaData: String = ""
    ): String {
        val inner = when (action) {
            "GetTransportInfo" -> """
                <CurrentTransportState>STOPPED</CurrentTransportState>
                <CurrentTransportStatus>OK</CurrentTransportStatus>
                <CurrentSpeed>1</CurrentSpeed>""".trimIndent()

            "GetPositionInfo" -> """
                <Track>1</Track>
                <TrackDuration>00:00:00</TrackDuration>
                <TrackMetaData>NOT_IMPLEMENTED</TrackMetaData>
                <TrackURI>$currentUri</TrackURI>
                <RelTime>00:00:00</RelTime>
                <AbsTime>00:00:00</AbsTime>
                <RelCount>2147483647</RelCount>
                <AbsCount>2147483647</AbsCount>""".trimIndent()

            "GetMediaInfo" -> """
                <NrTracks>1</NrTracks>
                <MediaDuration>00:00:00</MediaDuration>
                <CurrentURI>${xmlEscape(currentUri)}</CurrentURI>
                <CurrentURIMetaData>${xmlEscape(metaData)}</CurrentURIMetaData>
                <NextURI>NOT_IMPLEMENTED</NextURI>
                <NextURIMetaData>NOT_IMPLEMENTED</NextURIMetaData>
                <PlayMedium>NONE</PlayMedium>
                <RecordMedium>NOT_IMPLEMENTED</RecordMedium>
                <WriteStatus>NOT_IMPLEMENTED</WriteStatus>""".trimIndent()

            "GetVolume" -> "<CurrentVolume>100</CurrentVolume>"
            "GetMute" -> "<CurrentMute>0</CurrentMute>"
            "GetVolumeDB" -> "<CurrentVolume>0</CurrentVolume>"
            "GetVolumeDBRange" -> "<MinValue>-32767</MinValue><MaxValue>32767</MaxValue>"
            "ListPresets" -> "<CurrentPresetNameList>FactoryDefaults</CurrentPresetNameList>"

            "GetProtocolInfo" -> """
                <Source></Source>
                <Sink>http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,http-get:*:video/mpeg:*,
http-get:*:video/x-flv:*,http-get:*:video/x-msvideo:*,http-get:*:application/x-mpegURL:*,
http-get:*:application/vnd.apple.mpegurl:*,http-get:*:audio/mpeg:*,http-get:*:audio/mp4:*,
http-get:*:audio/x-wav:*,http-get:*:audio/aac:*,http-get:*:application/octet-stream:*</Sink>""".trimIndent().replace("\n", "")

            "GetCurrentConnectionIDs" -> "<ConnectionIDs>0</ConnectionIDs>"
            "GetCurrentConnectionInfo" -> """
                <RcsID>0</RcsID>
                <AVTransportID>0</AVTransportID>
                <ProtocolInfo>http-get:*:video/mp4:*</ProtocolInfo>
                <PeerConnectionManager></PeerConnectionManager>
                <PeerConnectionID>-1</PeerConnectionID>
                <Direction>Input</Direction>
                <Status>OK</Status>""".trimIndent()

            else -> ""
        }
        return soapResponse(service, action, inner)
    }

    data class TransportArgs(val currentUri: String?, val metaData: String?)

    /** 从 SetAVTransportURI 的 SOAP body 中取出地址与 DIDL 元数据 */
    fun parseSetAvTransportUri(body: String): TransportArgs {
        val uri = extractTag(body, "CurrentURI")?.let(::xmlUnescape)
        val metaRaw = extractTag(body, "CurrentURIMetaData")
            ?.removePrefix("<![CDATA[")
            ?.removeSuffix("]]>")
        return TransportArgs(uri, metaRaw?.let(::xmlUnescape))
    }

    private fun extractTag(body: String, tag: String): String? {
        val regex = Regex(
            "<(?:[\\w.-]+:)?$tag(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[\\w.-]+:)?$tag>",
            RegexOption.IGNORE_CASE
        )
        return regex.find(body)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** 从 DIDL-Lite 元数据里取 res 的 URL */
    fun extractResUrl(metaData: String?): String? {
        if (metaData.isNullOrBlank()) return null
        val regex = Regex(
            "<(?:[\\w.-]+:)?res(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[\\w.-]+:)?res>",
            RegexOption.IGNORE_CASE
        )
        return regex.find(metaData)?.groupValues?.get(1)?.trim()?.let(::xmlUnescape)
    }

    /** 从 DIDL-Lite 元数据里取 protocolInfo */
    fun extractProtocolInfo(metaData: String?): String {
        if (metaData.isNullOrBlank()) return ""
        val tag = Regex("<(?:[\\w.-]+:)?res\\b[^>]*>", RegexOption.IGNORE_CASE)
            .find(metaData)?.value ?: return ""
        val regex = Regex("protocolInfo\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
        val match = regex.find(tag) ?: return ""
        return match.groupValues[1].ifBlank { match.groupValues[2] }
    }

    /** 从 DIDL-Lite 元数据里取标题 */
    fun extractTitle(metaData: String?): String? {
        if (metaData.isNullOrBlank()) return null
        val regex = Regex(
            "<(?:[\\w.-]+:)?title(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[\\w.-]+:)?title>",
            RegexOption.IGNORE_CASE
        )
        return regex.find(metaData)?.groupValues?.get(1)?.trim()?.let(::xmlUnescape)
    }
}
