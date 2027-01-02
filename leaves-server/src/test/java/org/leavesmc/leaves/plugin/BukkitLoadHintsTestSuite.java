package org.leavesmc.leaves.plugin;

import com.google.common.graph.GraphBuilder;
import com.google.common.graph.Graphs;
import com.google.common.graph.MutableGraph;
import io.papermc.paper.plugin.TestPluginMeta;
import io.papermc.paper.plugin.entrypoint.strategy.TopographicGraphSorter;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BukkitLoadHintsTestSuite {
    private final Map<String, TestPluginMeta> plugins = new HashMap<>();
    private TestPluginMeta meta(String name) {
        return plugins.computeIfAbsent(name, TestPluginMeta::new);
    }

    @Test void overlappingCycles() {
        var edges = new ArrayList<>(List.of("CMI eco", "eco ItemsAdder", "ItemsAdder Skript", "Skript Residence",
            "Residence CMI", "eco MythicMobs", "MythicMobs Residence", "ItemsAdder MMOItems",
            "MMOItems MythicLib", "MythicLib Residence", "MMOItems Residence"));
        meta("eco").setLoadBefore(List.of("CMI"));
        meta("MMOItems").setHardDependencies(List.of("MythicLib"));
        for (int seed = 0; seed < 500; seed++) {
            Collections.shuffle(edges, new Random(seed));
            MutableGraph<String> graph = GraphBuilder.directed().build();
            for (String pair : edges) {
                var p = pair.split(" ");
                graph.putEdge(p[0], p[1]);
            }
            assertNotNull(BukkitLoadHints.resolve(graph, this::meta));
            assertFalse(graph.hasEdgeConnecting("CMI", "eco"));
            assertEquals(edges.size() - 1, graph.edges().size());
            var order = TopographicGraphSorter.sortGraph(graph).reversed();
            assertTrue(order.indexOf("MythicLib") < order.indexOf("MMOItems"));
            assertTrue(order.indexOf("CMI") < order.indexOf("Residence"));
        }
    }

    @Test void preserveOtherGraphs() {
        MutableGraph<String> graph = GraphBuilder.directed().build();
        graph.putEdge("A", "B");
        meta("B").setLoadBefore(List.of("A"));
        assertNull(BukkitLoadHints.resolve(graph, this::meta));
        graph.putEdge("B", "C");
        graph.putEdge("C", "A");
        var original = Graphs.copyOf(graph);
        assertNull(BukkitLoadHints.resolve(graph, n -> n.equals("C") ? null : meta(n)));
        meta("A").setHardDependencies(List.of("B"));
        assertNull(BukkitLoadHints.resolve(graph, this::meta));
        meta("A").setHardDependencies(List.of());
        meta("A").setSoftDependencies(List.of("B"));
        assertNull(BukkitLoadHints.resolve(graph, this::meta));
        meta("A").setSoftDependencies(List.of());
        meta("C").setLoadBefore(List.of("B"));
        assertNull(BukkitLoadHints.resolve(graph, this::meta));
        assertEquals(original, graph);
    }
}
