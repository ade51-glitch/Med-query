package com.example

import com.example.data.local.ClinicConfigDao
import com.example.data.local.ClinicConfigEntity
import com.example.data.local.DeskDao
import com.example.data.local.DeskEntity
import com.example.data.local.TokenDao
import com.example.data.local.TokenEntity
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenStatus
import com.example.data.repository.RoomQueueRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class QueueRepositoryTest {

    private lateinit var repository: RoomQueueRepository

    @Before
    fun setup() {
        repository = RoomQueueRepository(
            tokenDao = FakeTokenDao(),
            deskDao = FakeDeskDao(),
            configDao = FakeClinicConfigDao()
        )
    }

    @Test
    fun initialSeedCreatesCleanClinicWithCustomNameAndStarterRooms() = runTest {
        repository.ensureSeeded(initialClinicName = "City Care Clinic")
        val tokens = repository.tokensFlow.first()
        val desks = repository.desksFlow.first()
        val settings = repository.settingsFlow.first()

        assertEquals(0, tokens.size)
        assertEquals(3, desks.size)
        assertEquals("Doctor Room 1", desks.first().name)
        assertEquals("ڈاکٹر روم 1", desks.first().urduName)
        assertEquals("City Care Clinic", settings.clinicName)
        assertEquals(1, settings.nextTokenNumber)
    }

    @Test
    fun callNextTokenPromotesFirstIssuedTokenAndMovesPreviousToDone() = runTest {
        repository.ensureSeeded("Alpha Clinic")
        val desks = repository.desksFlow.first()
        val docDesk = desks.first()

        repository.issueNewToken(ServiceCategory.DOCTOR, docDesk, patientName = "Ahmed")
        repository.issueNewToken(ServiceCategory.DOCTOR, docDesk, patientName = "Zainab")

        val first = repository.callNextToken()
        assertNotNull(first)
        assertEquals(1, first?.tokenNumber)

        val second = repository.callNextToken()
        assertNotNull(second)
        assertEquals(2, second?.tokenNumber)

        val tokens = repository.tokensFlow.first()
        val serving = tokens.firstOrNull { it.status == TokenStatus.SERVING }
        val token1 = tokens.first { it.tokenNumber == 1 }

        assertEquals(2, serving?.tokenNumber)
        assertEquals(TokenStatus.DONE, token1.status)
    }

    @Test
    fun callNextWithDeskFilterPrioritizesActiveDeskToken() = runTest {
        repository.ensureSeeded("Beta Clinic")
        val desks = repository.desksFlow.first()
        val docDesk = desks.first { it.category == ServiceCategory.DOCTOR }
        val labDesk = desks.first { it.category == ServiceCategory.LAB }

        repository.issueNewToken(ServiceCategory.DOCTOR, docDesk, patientName = "Ali")
        repository.issueNewToken(ServiceCategory.LAB, labDesk, patientName = "Bilal")
        repository.setActiveDesk(labDesk.id)

        val promoted = repository.callNextToken(filterByActiveDesk = true)
        assertEquals(2, promoted?.tokenNumber)
        assertEquals("Bilal", promoted?.patientName)
        assertEquals(labDesk.name, promoted?.deskName)
    }

    @Test
    fun markCurrentNoShowAndRecallMovesTokenBackToWaiting() = runTest {
        repository.ensureSeeded("Care Clinic")
        val desk = repository.desksFlow.first().first()
        val t1 = repository.issueNewToken(ServiceCategory.DOCTOR, desk, "Usman")
        repository.callNextToken()

        repository.markCurrentNoShow()
        var tokens = repository.tokensFlow.first()
        assertNull(tokens.firstOrNull { it.status == TokenStatus.SERVING })
        assertEquals(TokenStatus.NO_SHOW, tokens.first { it.id == t1.id }.status)

        repository.recallTokenToQueue(t1.id)
        tokens = repository.tokensFlow.first()
        assertEquals(TokenStatus.WAITING, tokens.first { it.id == t1.id }.status)
    }

    @Test
    fun callSpecificNumberOutOfSequenceCreatesOrPromotesToken() = runTest {
        repository.ensureSeeded("Demo Clinic")
        val called = repository.callSpecificNumber(25)
        assertEquals(25, called.tokenNumber)
        assertEquals(TokenStatus.SERVING, called.status)

        val settings = repository.settingsFlow.first()
        assertEquals(26, settings.nextTokenNumber)
    }

    @Test
    fun issueNewTokenAndResetDailyCounterWorkCorrectly() = runTest {
        repository.ensureSeeded("Nova Clinic")
        val desks = repository.desksFlow.first()
        val issued = repository.issueNewToken(ServiceCategory.LAB, desks.first(), "Ayesha")

        assertEquals(1, issued.tokenNumber)
        assertEquals("Ayesha", issued.patientName)
        assertEquals(ServiceCategory.LAB, issued.category)
        assertEquals(2, repository.settingsFlow.first().nextTokenNumber)

        repository.resetDailyCounter(clearExistingTokens = true)
        assertEquals(1, repository.settingsFlow.first().nextTokenNumber)
        assertEquals(0, repository.tokensFlow.first().size)
    }

    private class FakeTokenDao : TokenDao {
        private val items = MutableStateFlow<List<TokenEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAllTokens(): Flow<List<TokenEntity>> =
            items.map { list -> list.sortedWith(compareBy<TokenEntity> { it.tokenNumber }.thenBy { it.id }) }

        override suspend fun getTokenCount(): Int = items.value.size

        override suspend fun getCurrentServing(): TokenEntity? =
            items.value.firstOrNull { it.status == TokenStatus.SERVING.name }

        override suspend fun getNextWaiting(): TokenEntity? =
            items.value
                .filter { it.status == TokenStatus.WAITING.name }
                .sortedWith(compareBy<TokenEntity> { it.tokenNumber }.thenBy { it.id })
                .firstOrNull()

        override suspend fun findByTokenNumber(tokenNumber: Int): TokenEntity? =
            items.value.lastOrNull { it.tokenNumber == tokenNumber }

        override suspend fun findById(id: Long): TokenEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun insertToken(token: TokenEntity): Long {
            val assignedId = if (token.id == 0L) nextId++ else token.id
            val stored = token.copy(id = assignedId)
            items.value = items.value.filterNot { it.id == assignedId } + stored
            return assignedId
        }

        override suspend fun insertTokens(tokens: List<TokenEntity>) {
            tokens.forEach { insertToken(it) }
        }

        override suspend fun updateToken(token: TokenEntity) {
            items.value = items.value.map { if (it.id == token.id) token else it }
        }

        override suspend fun clearAllTokens() {
            items.value = emptyList()
        }
    }

    private class FakeDeskDao : DeskDao {
        private val desks = MutableStateFlow<List<DeskEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAllDesks(): Flow<List<DeskEntity>> =
            desks.map { it.sortedBy { desk -> desk.id } }

        override suspend fun getDeskCount(): Int = desks.value.size

        override suspend fun getDeskById(id: Long): DeskEntity? =
            desks.value.firstOrNull { it.id == id }

        override suspend fun getFirstDesk(): DeskEntity? =
            desks.value.minByOrNull { it.id }

        override suspend fun insertDesk(desk: DeskEntity): Long {
            val assignedId = if (desk.id == 0L) nextId++ else {
                if (desk.id >= nextId) nextId = desk.id + 1
                desk.id
            }
            val stored = desk.copy(id = assignedId)
            desks.value = desks.value.filterNot { it.id == assignedId } + stored
            return assignedId
        }

        override suspend fun insertDesks(desks: List<DeskEntity>) {
            desks.forEach { insertDesk(it) }
        }

        override suspend fun updateDesk(desk: DeskEntity) {
            desks.value = desks.value.map { if (it.id == desk.id) desk else it }
        }

        override suspend fun deleteDeskById(id: Long) {
            desks.value = desks.value.filterNot { it.id == id }
        }
    }

    private class FakeClinicConfigDao : ClinicConfigDao {
        private val config = MutableStateFlow<ClinicConfigEntity?>(null)

        override fun observeConfig(): Flow<ClinicConfigEntity?> = config

        override suspend fun getConfig(): ClinicConfigEntity? = config.value

        override suspend fun saveConfig(config: ClinicConfigEntity) {
            this.config.value = config
        }
    }
}
