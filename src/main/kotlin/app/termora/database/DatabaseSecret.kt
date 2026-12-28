package app.termora.database

import app.termora.ApplicationScope
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.core.eq
import org.apache.commons.lang3.StringUtils
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

internal class DatabaseSecret(
    database: Database,
    beforeMigration: () -> Unit = { ProfileBackup.current.beforeMigration() },
    protect: (String) -> String = { ProfileVault.protect(it) },
    unlock: (String) -> String = ProfileVault::open,
) {

    companion object {
        private const val VAULT = "__DB_VAULT"
        private const val PASSWORD = "__DB_PASSWORD"
        private const val SALT = "__DB_SALT"

        fun getInstance(database: Database): DatabaseSecret {
            return ApplicationScope.forApplicationScope()
                .getOrCreate(DatabaseSecret::class) { DatabaseSecret(database) }
        }

        fun getInstance(): DatabaseSecret {
            return ApplicationScope.forApplicationScope().get(DatabaseSecret::class)
        }
    }

    @Volatile
    var password: String = StringUtils.EMPTY
        private set

    @Volatile
    var salt: String = StringUtils.EMPTY
        private set

    init {
        val settings = transaction(database) {
            val rows = UnsafeSettingEntity.selectAll().map { it[UnsafeSettingEntity.name] to it[UnsafeSettingEntity.value] }
            val values = rows.toMap()
            check(values.size == rows.size) { "Ambiguous profile key" }
            if (VAULT !in values && PASSWORD !in values) {
                exec("SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('tb_setting', 'tb_data')") {
                    check(it.next() && it.getInt(1) == 0) { "Existing profile has no key" }
                }
            }
            values
        }
        val wrapped = settings[VAULT]
        val legacy = settings[PASSWORD]
        if (wrapped != null) {
            check(legacy == null) { "Incompatible profile versions" }
            password = unlock(wrapped)
            salt = settings.getValue(SALT)
        } else {
            check((legacy == null) == (settings[SALT] == null)) { "Incomplete profile key" }
            if (legacy != null) {
                require(legacy.isNotBlank() && !settings[SALT].isNullOrBlank())
                beforeMigration()
            }
            password = legacy ?: ProfileVault.randomHex(32)
            salt = settings[SALT] ?: ProfileVault.randomHex(16)
            val protected = protect(password)
            transaction(database) {
                exec("PRAGMA secure_delete = ON", explicitStatementType = org.jetbrains.exposed.v1.core.statements.StatementType.SELECT) { check(it.next() && it.getInt(1) == 1) }
                UnsafeSettingEntity.insert {
                    it[name] = VAULT
                    it[value] = protected
                }
                if (legacy != null) {
                    check(UnsafeSettingEntity.deleteWhere { UnsafeSettingEntity.name eq PASSWORD } == 1)
                } else {
                    UnsafeSettingEntity.insert {
                        it[name] = SALT
                        it[value] = salt
                    }
                }
            }
        }
    }
}
