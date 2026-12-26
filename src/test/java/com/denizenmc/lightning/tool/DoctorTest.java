package com.denizenmc.lightning.tool;

import com.denizenmc.lightning.Lightning;
import com.denizenmc.lightning.charge.Charger;
import com.denizenmc.lightning.spark.Sparks;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DoctorTest {

    @Test
    void defaultConfigHasNoFindings() {
        Charger charger = mock(Charger.class);
        when(charger.knows(anyString())).thenAnswer(call -> List.of("center", "charge", "clock", "gradient", "gray", "green", "yellow").contains(call.<String>getArgument(0)));
        Lightning plugin = mock(Lightning.class);
        when(plugin.charger()).thenReturn(charger);
        Sparks sparks = mock(Sparks.class);
        when(plugin.sparks()).thenReturn(sparks);

        List<Doctor.Finding> findings = new ArrayList<>();
        new Doctor(plugin).scan("Lightning/config.yml", Path.of("src/main/resources/config.yml"), findings);
        assertEquals(List.of(), findings);
    }
}
