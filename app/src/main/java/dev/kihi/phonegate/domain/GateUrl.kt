package dev.kihi.phonegate.domain

import java.net.InetAddress

object GateUrl {
    const val PORT = 8765

    fun base(address: InetAddress): String = "http://${address.hostAddress}:$PORT"

    /** What the owner runs once on their computer. It holds the token, so it is a secret. */
    fun connectCommand(address: InetAddress, token: String): String =
        "claude mcp add --transport http phone ${base(address)}/mcp --header \"Authorization: Bearer $token\""
}
