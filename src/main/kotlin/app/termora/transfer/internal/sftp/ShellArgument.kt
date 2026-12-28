package app.termora.transfer.internal.sftp

internal fun shellArgument(value: String): String {
    require('\u0000' !in value)
    return "'" + value.replace("'", "'\\''") + "'"
}
