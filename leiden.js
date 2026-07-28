(function initialiseEdboLeiden(root, factory) {
    const api = factory();
    if (typeof module === 'object' && module.exports) module.exports = api;
    if (root) root.EdboLeiden = api;
})(typeof globalThis === 'undefined' ? this : globalThis, function createEdboLeiden() {
    'use strict';

    const DEFAULT_TOLERANCE = 1e-12;

    function assert(condition, message) {
        if (!condition) throw new Error(message);
    }

    function compactPartition(partition) {
        const identifiers = new Map();
        return Array.from(partition, value => {
            assert(Number.isInteger(value) && value >= 0,
                `Invalid community identifier: ${value}`);
            if (!identifiers.has(value)) identifiers.set(value, identifiers.size);
            return identifiers.get(value);
        });
    }

    function partitionCount(partition) {
        return partition.length ? Math.max(...partition) + 1 : 0;
    }

    function samePartition(left, right) {
        if (left.length !== right.length) return false;
        const normalizedLeft = compactPartition(left);
        const normalizedRight = compactPartition(right);
        return normalizedLeft.every((value, index) => value === normalizedRight[index]);
    }

    function buildGraph(count, rawEdges) {
        assert(Number.isInteger(count) && count >= 0, 'Graph vertex count must be non-negative.');
        const merged = new Map();
        for (const rawEdge of rawEdges || []) {
            const source = Number(rawEdge.source);
            const target = Number(rawEdge.target);
            const weight = Number(rawEdge.weight);
            assert(Number.isInteger(source) && source >= 0 && source < count,
                `Invalid edge source: ${rawEdge.source}`);
            assert(Number.isInteger(target) && target >= 0 && target < count,
                `Invalid edge target: ${rawEdge.target}`);
            assert(Number.isFinite(weight) && weight >= 0,
                `Invalid edge weight: ${rawEdge.weight}`);
            if (weight === 0) continue;
            const left = Math.min(source, target);
            const right = Math.max(source, target);
            const key = `${left}:${right}`;
            const current = merged.get(key);
            if (current) current.weight += weight;
            else merged.set(key, {source: left, target: right, weight});
        }

        const edges = [...merged.values()].sort((left, right) =>
            left.source - right.source || left.target - right.target
        );
        const adjacency = Array.from({length: count}, () => new Map());
        const degree = Array(count).fill(0);
        const selfLoop = Array(count).fill(0);
        let totalWeight = 0;
        for (const edge of edges) {
            totalWeight += edge.weight;
            if (edge.source === edge.target) {
                selfLoop[edge.source] += edge.weight;
                adjacency[edge.source].set(
                    edge.source,
                    (adjacency[edge.source].get(edge.source) || 0) + 2 * edge.weight
                );
                degree[edge.source] += 2 * edge.weight;
            } else {
                adjacency[edge.source].set(
                    edge.target,
                    (adjacency[edge.source].get(edge.target) || 0) + edge.weight
                );
                adjacency[edge.target].set(
                    edge.source,
                    (adjacency[edge.target].get(edge.source) || 0) + edge.weight
                );
                degree[edge.source] += edge.weight;
                degree[edge.target] += edge.weight;
            }
        }
        return {count, edges, adjacency, degree, selfLoop, totalWeight};
    }

    function assertPartitionIsValid(partition, count) {
        assert(Array.isArray(partition) && partition.length === count,
            `Partition length ${partition?.length} does not match graph size ${count}.`);
        for (const community of partition) {
            assert(Number.isInteger(community) && community >= 0 && community < count,
                `Invalid community identifier: ${community}`);
        }
        return true;
    }

    function quality(graph, rawPartition, resolution = 1) {
        assert(Number.isFinite(resolution) && resolution >= 0,
            'Resolution must be non-negative.');
        assertPartitionIsValid(rawPartition, graph.count);
        if (!graph.totalWeight) return 0;
        const partition = compactPartition(rawPartition);
        const count = partitionCount(partition);
        const internalWeight = Array(count).fill(0);
        const totalDegree = Array(count).fill(0);
        graph.degree.forEach((value, node) => {
            totalDegree[partition[node]] += value;
        });
        for (const edge of graph.edges) {
            if (partition[edge.source] === partition[edge.target]) {
                internalWeight[partition[edge.source]] += edge.weight;
            }
        }
        const twiceWeight = 2 * graph.totalWeight;
        return internalWeight.reduce((result, weight, community) =>
            result + weight / graph.totalWeight
                - resolution * Math.pow(totalDegree[community] / twiceWeight, 2), 0
        );
    }

    function assertQualityNotDecreased(previousQuality, nextQuality, tolerance = 1e-10) {
        assert(nextQuality + tolerance >= previousQuality,
            `Leiden quality decreased: ${previousQuality} -> ${nextQuality}`);
        return true;
    }
    function createPartitionState(graph, rawPartition) {
        const partition = compactPartition(rawPartition);
        assertPartitionIsValid(partition, graph.count);
        const communityDegree = Array(graph.count).fill(0);
        const communitySize = Array(graph.count).fill(0);
        partition.forEach((community, node) => {
            communityDegree[community] += graph.degree[node];
            communitySize[community]++;
        });
        return {partition, communityDegree, communitySize};
    }

    function weightsToCommunities(graph, partition, node) {
        const weights = new Map();
        for (const [neighbor, weight] of graph.adjacency[node]) {
            if (neighbor === node) continue;
            const community = partition[neighbor];
            weights.set(community, (weights.get(community) || 0) + weight);
        }
        return weights;
    }

    function firstEmptyCommunity(state) {
        return state.communitySize.findIndex(size => size === 0);
    }

    function moveDeltaWithState(
            graph,
            state,
            node,
            targetCommunity,
            resolution,
            weights
    ) {
        const sourceCommunity = state.partition[node];
        if (sourceCommunity === targetCommunity) return 0;
        assert(targetCommunity >= 0 && targetCommunity < graph.count,
            `Invalid move target: ${targetCommunity}`);
        if (!graph.totalWeight) return 0;
        const nodeDegree = graph.degree[node];
        const sourceDegree = state.communityDegree[sourceCommunity];
        const targetDegree = state.communityDegree[targetCommunity] || 0;
        const incident = weights || weightsToCommunities(graph, state.partition, node);
        const sourceWeight = incident.get(sourceCommunity) || 0;
        const targetWeight = incident.get(targetCommunity) || 0;
        const internalDelta = (targetWeight - sourceWeight) / graph.totalWeight;
        const denominator = 4 * graph.totalWeight * graph.totalWeight;
        const penaltyDelta = -resolution * (
            Math.pow(sourceDegree - nodeDegree, 2)
                + Math.pow(targetDegree + nodeDegree, 2)
                - sourceDegree * sourceDegree
                - targetDegree * targetDegree
        ) / denominator;
        return internalDelta + penaltyDelta;
    }

    function moveDelta(graph, rawPartition, node, rawTarget, resolution = 1) {
        assert(Number.isInteger(node) && node >= 0 && node < graph.count,
            `Invalid move node: ${node}`);
        const state = createPartitionState(graph, rawPartition);
        let target = rawTarget;
        if (target === -1) {
            if (state.communitySize[state.partition[node]] === 1) return 0;
            target = firstEmptyCommunity(state);
        }
        return moveDeltaWithState(graph, state, node, target, resolution);
    }

    function applyMove(graph, state, node, targetCommunity) {
        const sourceCommunity = state.partition[node];
        if (sourceCommunity === targetCommunity) return;
        const degree = graph.degree[node];
        state.partition[node] = targetCommunity;
        state.communitySize[sourceCommunity]--;
        state.communitySize[targetCommunity]++;
        state.communityDegree[sourceCommunity] -= degree;
        state.communityDegree[targetCommunity] += degree;
    }

    function createSeededRandom(seed) {
        let value = Number(seed) >>> 0;
        return function random() {
            value += 0x6D2B79F5;
            let result = value;
            result = Math.imul(result ^ result >>> 15, result | 1);
            result ^= result + Math.imul(result ^ result >>> 7, result | 61);
            return ((result ^ result >>> 14) >>> 0) / 4294967296;
        };
    }

    function shuffled(values, random) {
        const result = [...values];
        for (let index = result.length - 1; index > 0; index--) {
            const target = Math.floor(random() * (index + 1));
            [result[index], result[target]] = [result[target], result[index]];
        }
        return result;
    }

    function fastLocalMove(graph, initialPartition, options = {}) {
        const resolution = Number(options.resolution ?? 1);
        const tolerance = Number(options.tolerance ?? DEFAULT_TOLERANCE);
        const random = options.random || createSeededRandom(options.seed ?? 42);
        const state = createPartitionState(graph, initialPartition);
        if (!graph.count || !graph.totalWeight) {
            return {partition: compactPartition(state.partition), moves: 0, visits: graph.count};
        }

        const queue = shuffled(Array.from({length: graph.count}, (_, node) => node), random);
        const queued = Array(graph.count).fill(true);
        let cursor = 0;
        let moves = 0;
        let visits = 0;
        while (cursor < queue.length) {
            const node = queue[cursor++];
            queued[node] = false;
            visits++;
            const source = state.partition[node];
            const incident = weightsToCommunities(graph, state.partition, node);
            const candidates = new Set([source, ...incident.keys()]);
            if (state.communitySize[source] > 1) {
                const empty = firstEmptyCommunity(state);
                if (empty >= 0) candidates.add(empty);
            }

            let bestCommunity = source;
            let bestDelta = tolerance;
            for (const candidate of [...candidates].sort((left, right) => left - right)) {
                if (candidate === source) continue;
                const delta = moveDeltaWithState(
                    graph,
                    state,
                    node,
                    candidate,
                    resolution,
                    incident
                );
                if (delta > bestDelta + tolerance
                        || (Math.abs(delta - bestDelta) <= tolerance
                            && delta > tolerance
                            && candidate < bestCommunity)) {
                    bestDelta = delta;
                    bestCommunity = candidate;
                }
            }

            if (bestCommunity === source) continue;
            applyMove(graph, state, node, bestCommunity);
            moves++;
            for (const neighbor of graph.adjacency[node].keys()) {
                if (neighbor === node || queued[neighbor]) continue;
                queued[neighbor] = true;
                queue.push(neighbor);
            }
        }
        return {partition: compactPartition(state.partition), moves, visits};
    }

    function groupNodes(partition) {
        const groups = new Map();
        partition.forEach((community, node) => {
            const members = groups.get(community) || [];
            members.push(node);
            groups.set(community, members);
        });
        return groups;
    }

    function subsetBoundaryWeight(graph, refined, coarse, refinedCommunity, parent) {
        let result = 0;
        for (let node = 0; node < graph.count; node++) {
            if (refined[node] !== refinedCommunity) continue;
            for (const [neighbor, weight] of graph.adjacency[node]) {
                if (neighbor === node) continue;
                if (coarse[neighbor] === parent && refined[neighbor] !== refinedCommunity) {
                    result += weight;
                }
            }
        }
        return result;
    }

    function isWellConnectedToParent(
            graph,
            state,
            coarse,
            parentDegree,
            refinedCommunity,
            parent,
            resolution,
            tolerance
    ) {
        if (!graph.totalWeight) return true;
        const subsetDegree = state.communityDegree[refinedCommunity];
        const remainingDegree = parentDegree[parent] - subsetDegree;
        if (remainingDegree <= tolerance || subsetDegree <= tolerance) return true;
        const boundary = subsetBoundaryWeight(
            graph,
            state.partition,
            coarse,
            refinedCommunity,
            parent
        );
        const expected = resolution * subsetDegree * remainingDegree
            / (2 * graph.totalWeight);
        return boundary + tolerance >= expected;
    }

    function chooseRefinementTarget(candidates, randomness, random) {
        if (!candidates.length) return null;
        if (!(randomness > 0)) {
            return candidates.reduce((best, candidate) =>
                candidate.delta > best.delta ? candidate : best
            );
        }
        const maximum = Math.max(...candidates.map(candidate => candidate.delta));
        const weighted = candidates.map(candidate => ({
            ...candidate,
            probability: Math.exp((candidate.delta - maximum) / randomness)
        }));
        const total = weighted.reduce((sum, candidate) => sum + candidate.probability, 0);
        let threshold = random() * total;
        for (const candidate of weighted) {
            threshold -= candidate.probability;
            if (threshold <= 0) return candidate;
        }
        return weighted[weighted.length - 1];
    }

    function constrainedRefinement(graph, coarsePartition, options = {}) {
        const resolution = Number(options.resolution ?? 1);
        const randomness = Number(options.randomness ?? 0.01);
        const tolerance = Number(options.tolerance ?? DEFAULT_TOLERANCE);
        const random = options.random || createSeededRandom(options.seed ?? 42);
        const coarse = compactPartition(coarsePartition);
        assertPartitionIsValid(coarse, graph.count);
        const parentCount = partitionCount(coarse);
        const parentDegree = Array(parentCount).fill(0);
        coarse.forEach((parent, node) => {
            parentDegree[parent] += graph.degree[node];
        });
        const state = createPartitionState(
            graph,
            Array.from({length: graph.count}, (_, node) => node)
        );
        let merges = 0;

        for (const members of groupNodes(coarse).values()) {
            for (const node of shuffled(members, random)) {
                const source = state.partition[node];
                if (state.communitySize[source] !== 1) continue;
                const parent = coarse[node];
                if (!isWellConnectedToParent(
                    graph,
                    state,
                    coarse,
                    parentDegree,
                    source,
                    parent,
                    resolution,
                    tolerance
                )) continue;

                const incident = weightsToCommunities(graph, state.partition, node);
                const candidates = [];
                for (const candidate of new Set(incident.keys())) {
                    if (candidate === source || state.communitySize[candidate] === 0) continue;
                    const representative = state.partition.findIndex(value => value === candidate);
                    if (representative < 0 || coarse[representative] !== parent) continue;
                    if (!isWellConnectedToParent(
                        graph,
                        state,
                        coarse,
                        parentDegree,
                        candidate,
                        parent,
                        resolution,
                        tolerance
                    )) continue;
                    const delta = moveDeltaWithState(
                        graph,
                        state,
                        node,
                        candidate,
                        resolution,
                        incident
                    );
                    if (delta > tolerance) candidates.push({community: candidate, delta});
                }
                const selected = chooseRefinementTarget(candidates, randomness, random);
                if (!selected) continue;
                applyMove(graph, state, node, selected.community);
                merges++;
            }
        }
        return {partition: compactPartition(state.partition), merges};
    }

    function aggregateGraph(graph, refinedPartition, coarsePartition, tolerance = 1e-10) {
        const refined = compactPartition(refinedPartition);
        const coarse = compactPartition(coarsePartition);
        assertPartitionIsValid(refined, graph.count);
        assertPartitionIsValid(coarse, graph.count);
        const aggregateCount = partitionCount(refined);
        const parentByRefined = Array(aggregateCount).fill(-1);
        refined.forEach((community, node) => {
            const parent = coarse[node];
            if (parentByRefined[community] < 0) parentByRefined[community] = parent;
            else assert(parentByRefined[community] === parent,
                'A refined community crosses a coarse-community boundary.');
        });
        const graphEdges = graph.edges.map(edge => ({
            source: refined[edge.source],
            target: refined[edge.target],
            weight: edge.weight
        }));
        const aggregated = buildGraph(aggregateCount, graphEdges);
        assert(Math.abs(aggregated.totalWeight - graph.totalWeight) <= tolerance,
            `Aggregation changed total edge weight: ${graph.totalWeight} -> ${aggregated.totalWeight}`);
        return {
            graph: aggregated,
            nodeToSupernode: refined,
            initialPartition: compactPartition(parentByRefined)
        };
    }

    function runCoreIteration(originalGraph, initialPartition, options, random) {
        let graph = originalGraph;
        let originalToCurrent = Array.from({length: originalGraph.count}, (_, node) => node);
        let levelPartition = compactPartition(initialPartition);
        let resultPartition = compactPartition(initialPartition);
        const levels = [];

        for (let level = 0; level < options.maxLevels; level++) {
            const local = fastLocalMove(graph, levelPartition, {
                resolution: options.resolution,
                tolerance: options.tolerance,
                random
            });
            resultPartition = compactPartition(
                originalToCurrent.map(node => local.partition[node])
            );
            const levelQuality = quality(
                originalGraph,
                resultPartition,
                options.resolution
            );
            const refined = constrainedRefinement(graph, local.partition, {
                resolution: options.resolution,
                randomness: options.randomness,
                tolerance: options.tolerance,
                random
            });
            levels.push({
                level,
                vertices: graph.count,
                communities: partitionCount(local.partition),
                refinedCommunities: partitionCount(refined.partition),
                moves: local.moves,
                visits: local.visits,
                refinementMerges: refined.merges,
                quality: levelQuality
            });
            const refinedCount = partitionCount(refined.partition);
            if (refinedCount >= graph.count) break;
            const aggregated = aggregateGraph(
                graph,
                refined.partition,
                local.partition,
                options.tolerance * 100
            );
            originalToCurrent = originalToCurrent.map(
                node => aggregated.nodeToSupernode[node]
            );
            graph = aggregated.graph;
            levelPartition = aggregated.initialPartition;
        }
        return {partition: resultPartition, levels};
    }

    function assertCommunitiesConnected(graph, rawPartition) {
        const partition = compactPartition(rawPartition);
        for (const members of groupNodes(partition).values()) {
            if (members.length <= 1) continue;
            const memberSet = new Set(members);
            const visited = new Set([members[0]]);
            const queue = [members[0]];
            while (queue.length) {
                const node = queue.pop();
                for (const [neighbor, weight] of graph.adjacency[node]) {
                    if (neighbor === node || weight <= 0
                            || !memberSet.has(neighbor) || visited.has(neighbor)) continue;
                    visited.add(neighbor);
                    queue.push(neighbor);
                }
            }
            assert(visited.size === members.length,
                `Community ${partition[members[0]]} is disconnected.`);
        }
        return true;
    }

    function positiveSingleNodeMove(graph, rawPartition, resolution, tolerance) {
        const state = createPartitionState(graph, rawPartition);
        for (let node = 0; node < graph.count; node++) {
            const source = state.partition[node];
            const incident = weightsToCommunities(graph, state.partition, node);
            const candidates = new Set(incident.keys());
            if (state.communitySize[source] > 1) {
                const empty = firstEmptyCommunity(state);
                if (empty >= 0) candidates.add(empty);
            }
            for (const candidate of candidates) {
                if (candidate === source) continue;
                const delta = moveDeltaWithState(
                    graph,
                    state,
                    node,
                    candidate,
                    resolution,
                    incident
                );
                if (delta > tolerance) return {node, source, target: candidate, delta};
            }
        }
        return null;
    }

    function assertNoPositiveSingleNodeMove(
            graph,
            partition,
            resolution = 1,
            tolerance = 1e-10
    ) {
        const move = positiveSingleNodeMove(graph, partition, resolution, tolerance);
        assert(!move,
            move ? `Positive single-node move remains: ${JSON.stringify(move)}` : '');
        return true;
    }

    function runLeiden(rawGraph, rawOptions = {}) {
        const graph = rawGraph?.adjacency
            ? rawGraph
            : buildGraph(rawGraph.count, rawGraph.edges);
        const options = {
            resolution: Number(rawOptions.resolution ?? 1),
            iterations: Number(rawOptions.iterations ?? -1),
            maxIterations: Number(rawOptions.maxIterations ?? 32),
            maxLevels: Number(rawOptions.maxLevels ?? 32),
            seed: Number(rawOptions.seed ?? 42) >>> 0,
            randomness: Number(rawOptions.randomness ?? 0.01),
            tolerance: Number(rawOptions.tolerance ?? DEFAULT_TOLERANCE)
        };
        assert(Number.isFinite(options.resolution) && options.resolution >= 0,
            'Resolution must be non-negative.');
        assert(Number.isInteger(options.iterations), 'Iterations must be an integer.');
        assert(Number.isInteger(options.maxIterations) && options.maxIterations > 0,
            'maxIterations must be a positive integer.');
        assert(Number.isInteger(options.maxLevels) && options.maxLevels > 0,
            'maxLevels must be a positive integer.');
        assert(Number.isFinite(options.randomness) && options.randomness >= 0,
            'Randomness must be non-negative.');

        let partition = rawOptions.initialMembership
            ? compactPartition(rawOptions.initialMembership)
            : Array.from({length: graph.count}, (_, node) => node);
        assertPartitionIsValid(partition, graph.count);
        const random = createSeededRandom(options.seed);
        let previousQuality = quality(graph, partition, options.resolution);
        const history = [];
        let converged = options.iterations === 0;
        const requestedIterations = options.iterations < 0
            ? options.maxIterations
            : Math.min(options.iterations, options.maxIterations);

        for (let iteration = 0; iteration < requestedIterations; iteration++) {
            const before = partition;
            const core = runCoreIteration(graph, before, options, random);
            const next = compactPartition(core.partition);
            const nextQuality = quality(graph, next, options.resolution);
            assertQualityNotDecreased(
                previousQuality,
                nextQuality,
                options.tolerance * 100
            );
            const changed = !samePartition(before, next);
            const improvement = nextQuality - previousQuality;
            history.push({
                iteration,
                quality: nextQuality,
                improvement,
                changed,
                levels: core.levels
            });
            partition = next;
            previousQuality = nextQuality;
            if (options.iterations < 0 && !changed && improvement <= options.tolerance) {
                converged = true;
                break;
            }
        }

        assertPartitionIsValid(partition, graph.count);
        assertCommunitiesConnected(graph, partition);
        if (options.iterations < 0) {
            assert(converged, `Leiden did not converge within ${options.maxIterations} iterations.`);
            assertNoPositiveSingleNodeMove(
                graph,
                partition,
                options.resolution,
                Math.max(1e-10, options.tolerance * 100)
            );
        }
        return {
            partition: compactPartition(partition),
            quality: previousQuality,
            communities: partitionCount(compactPartition(partition)),
            iterations: history.length,
            levels: history.reduce((sum, item) => sum + item.levels.length, 0),
            seed: options.seed,
            randomness: options.randomness,
            resolution: options.resolution,
            converged,
            history,
            diagnostics: {
                partitionValid: true,
                communitiesConnected: true,
                qualityNotDecreased: true,
                noPositiveSingleNodeMove: options.iterations < 0
            }
        };
    }

    function runLeidenBestOf(rawGraph, rawOptions = {}) {
        const starts = Math.max(1, Number(rawOptions.starts ?? 1) | 0);
        const baseSeed = Number(rawOptions.seed ?? 42) >>> 0;
        let best = null;
        const attemptedSeeds = [];
        for (let start = 0; start < starts; start++) {
            const seed = (baseSeed + Math.imul(start, 0x9E3779B1)) >>> 0;
            attemptedSeeds.push(seed);
            const candidate = runLeiden(rawGraph, {...rawOptions, seed});
            if (!best
                    || candidate.quality > best.quality + DEFAULT_TOLERANCE
                    || (Math.abs(candidate.quality - best.quality) <= DEFAULT_TOLERANCE
                        && candidate.communities < best.communities)) {
                best = candidate;
            }
        }
        return {
            ...best,
            baseSeed,
            starts,
            attemptedSeeds
        };
    }
    return Object.freeze({
        aggregateGraph,
        assertCommunitiesConnected,
        assertNoPositiveSingleNodeMove,
        assertPartitionIsValid,
        assertQualityNotDecreased,
        buildGraph,
        compactPartition,
        constrainedRefinement,
        createSeededRandom,
        fastLocalMove,
        moveDelta,
        partitionCount,
        positiveSingleNodeMove,
        quality,
        runLeiden,
        runLeidenBestOf,
        samePartition
    });
});
