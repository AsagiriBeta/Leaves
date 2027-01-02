package org.leavesmc.leaves.plugin;

import com.google.common.graph.EndpointPair;
import com.google.common.graph.Graphs;
import com.google.common.graph.MutableGraph;
import io.papermc.paper.plugin.configuration.PluginMeta;

import java.util.function.Function;

public final class BukkitLoadHints {
    private BukkitLoadHints() {}

    // Paper's edges point from the dependent to its prerequisite. Only called after sorting fails.
    public static EndpointPair<String> resolve(MutableGraph<String> graph, Function<String, PluginMeta> bukkit) {
        EndpointPair<String> candidate = null;
        for (var edge : graph.edges()) {
            PluginMeta after = bukkit.apply(edge.source());
            PluginMeta before = bukkit.apply(edge.target());
            if (after == null || before == null || !before.getLoadBeforePlugins().contains(edge.source())
                || after.getPluginDependencies().contains(edge.target())
                || after.getPluginSoftDependencies().contains(edge.target())) {
                continue;
            }

            // Never change a mixed Paper/Bukkit cycle or a cycle through a provided alias.
            var reachable = Graphs.reachableNodes(graph, edge.target());
            if (!reachable.contains(edge.source())) continue;
            var returning = Graphs.reachableNodes(Graphs.transpose(graph), edge.source());
            if (reachable.stream().anyMatch(name -> returning.contains(name) && bukkit.apply(name) == null)) continue;

            var trial = Graphs.copyOf(graph);
            trial.removeEdge(edge);
            if (Graphs.hasCycle(trial)) continue;
            if (candidate != null) return null; // Ambiguous: leave Paper's policy in control.
            candidate = edge;
        }
        if (candidate != null) graph.removeEdge(candidate);
        return candidate;
    }
}
