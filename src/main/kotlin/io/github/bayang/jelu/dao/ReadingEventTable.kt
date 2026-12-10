package io.github.bayang.jelu.dao

import io.github.bayang.jelu.dto.ReadingEventDto
import io.github.bayang.jelu.dto.ReadingEventStatsDto
import io.github.bayang.jelu.dto.ReadingEventWithoutUserBookDto
import org.jetbrains.exposed.dao.UUIDEntity
import org.jetbrains.exposed.dao.UUIDEntityClass
import org.jetbrains.exposed.dao.id.EntityID
import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.ReferenceOption
import org.jetbrains.exposed.sql.javatime.timestamp
import java.time.Instant
import java.util.UUID

object ReadingEventTable : UUIDTable("reading_event") {
    val creationDate = timestamp("creation_date")
    val modificationDate = timestamp("modification_date")
    val userBook = reference("user_book", UserBookTable, onDelete = ReferenceOption.CASCADE)
    val eventType = enumerationByName("event_type", 200, ReadingEventType::class)
    val startDate = timestamp("start_date")
    val endDate = timestamp("end_date").nullable()
}

class ReadingEvent(
    id: EntityID<UUID>,
) : UUIDEntity(id) {
    companion object : UUIDEntityClass<ReadingEvent>(ReadingEventTable)

    var creationDate by ReadingEventTable.creationDate
    var modificationDate by ReadingEventTable.modificationDate
    var userBook by UserBook referencedOn ReadingEventTable.userBook
    var eventType by ReadingEventTable.eventType
    var startDate by ReadingEventTable.startDate
    var endDate by ReadingEventTable.endDate
    val lastEventDate: Instant
        get() {
            if (endDate != null) {
                return endDate as Instant
            }
            return startDate
        }

    fun toReadingEventDto(): ReadingEventDto =
        ReadingEventDto(
            id = this.id.value,
            creationDate = this.creationDate,
            modificationDate = this.modificationDate,
            userBook = this.userBook.toUserBookWithoutEventsDto(),
            eventType = this.eventType,
            startDate = this.startDate,
            endDate = this.endDate,
        )

    fun toReadingEventStatsDto(): ReadingEventStatsDto =
        ReadingEventStatsDto(
            id = this.id.value,
            creationDate = this.creationDate,
            modificationDate = this.modificationDate,
            priceInCents = this.userBook.priceInCents,
            eventType = this.eventType,
            startDate = this.startDate,
            userBookId = this.userBook.id.value,
            pageCount = this.userBook.book.pageCount,
            endDate = this.endDate,
        )

    fun toReadingEventWithoutUserBookDto(): ReadingEventWithoutUserBookDto =
        ReadingEventWithoutUserBookDto(
            id = this.id.value,
            creationDate = this.creationDate,
            modificationDate = this.modificationDate,
            eventType = this.eventType,
            startDate = this.startDate,
            endDate = this.endDate,
        )
}

enum class ReadingEventType {
    FINISHED,
    DROPPED,
    CURRENTLY_READING,
    MARKED_OWNED,
    MARKED_TO_READ,
    MARKED_BORROWED,
    ;

    /**
     * Status events (owned, to read, borrowed) only toggle the matching flag on the user book. They are not a
     * reading state, so they never become lastReadingEvent (upstream jelu keeps these as plain flags).
     */
    val isStatus: Boolean
        get() = this == MARKED_OWNED || this == MARKED_TO_READ || this == MARKED_BORROWED
}
