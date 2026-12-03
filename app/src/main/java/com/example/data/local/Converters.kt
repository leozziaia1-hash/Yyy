package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.BatterySource
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PeripheralCategory
import com.example.data.model.PointerShape
import com.example.data.model.TransportType

class Converters {
    @TypeConverter
    fun fromCategory(value: PeripheralCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): PeripheralCategory =
        PeripheralCategory.entries.firstOrNull { it.name == value } ?: PeripheralCategory.MOUSE

    @TypeConverter
    fun fromTransport(value: TransportType): String = value.name

    @TypeConverter
    fun toTransport(value: String): TransportType =
        TransportType.entries.firstOrNull { it.name == value } ?: TransportType.DUAL

    @TypeConverter
    fun fromBatterySource(value: BatterySource): String = value.name

    @TypeConverter
    fun toBatterySource(value: String): BatterySource =
        BatterySource.entries.firstOrNull { it.name == value } ?: BatterySource.NONE

    @TypeConverter
    fun fromPointerShape(value: PointerShape): String = value.name

    @TypeConverter
    fun toPointerShape(value: String): PointerShape =
        PointerShape.entries.firstOrNull { it.name == value } ?: PointerShape.TACTICAL_ARROW

    @TypeConverter
    fun fromInputTrigger(value: InputTrigger): String = value.name

    @TypeConverter
    fun toInputTrigger(value: String): InputTrigger =
        InputTrigger.entries.firstOrNull { it.name == value } ?: InputTrigger.SIDE_BACK

    @TypeConverter
    fun fromMappedAction(value: MappedAction): String = value.name

    @TypeConverter
    fun toMappedAction(value: String): MappedAction =
        MappedAction.entries.firstOrNull { it.name == value } ?: MappedAction.GLOBAL_BACK
}
