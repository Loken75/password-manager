package com.jcraft.jsch

/** Session sans réseau dont l'ouverture d'un canal échoue. Ici, car le constructeur est propre au paquet. */
class TestSession(jsch: JSch) : Session(jsch, "coffre", "127.0.0.1", 22) {
    var connected = false
        private set

    override fun connect(timeout: Int) { connected = true }
    override fun openChannel(type: String): Channel = throw JSchException("channel refused")
    override fun disconnect() { connected = false }
}
