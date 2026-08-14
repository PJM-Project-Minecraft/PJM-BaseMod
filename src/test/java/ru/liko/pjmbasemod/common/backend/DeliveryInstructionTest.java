package ru.liko.pjmbasemod.common.backend;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeliveryInstructionTest {

    @Test
    void parsesRestrictedRoleAndBuildsSafeLuckPermsCommand() {
        DeliveryInstruction instruction = DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":7,"nick":"Liko","delivery":{"type":"role","roleId":"uav_operator"}}
                """).getAsJsonObject());

        assertEquals(7L, instruction.id());
        assertEquals("lp user Liko permission set pjmbasemod.role.unlock.uav_operator true",
                instruction.luckPermsCommand());
    }

    @Test
    void parsesItem() {
        DeliveryInstruction instruction = DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":8,"nick":"Liko","delivery":{"type":"item","itemId":"minecraft:diamond","count":3}}
                """).getAsJsonObject());

        assertEquals(DeliveryInstruction.Type.ITEM, instruction.type());
        assertEquals("minecraft:diamond", instruction.itemId());
        assertEquals(3, instruction.count());
    }

    @Test
    void rejectsCommandInjectionAndUnknownDelivery() {
        assertThrows(IllegalArgumentException.class, () -> DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":9,"nick":"Liko op Liko","delivery":{"type":"role","roleId":"uav_operator"}}
                """).getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":10,"nick":"Liko","delivery":{"type":"role","roleId":"assault"}}
                """).getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":10,"nick":"Liko","delivery":{"type":"role","roleId":"does_not_exist"}}
                """).getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeliveryInstruction.parse(JsonParser.parseString("""
                {"id":11,"nick":"Liko","delivery":{"type":"item","itemId":"bad id","count":1}}
                """).getAsJsonObject()));
    }
}
