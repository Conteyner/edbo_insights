const test = require('node:test');
const assert = require('node:assert/strict');
const Leiden = require('../../js/leiden.js');

const EPSILON = 1e-10;

function edge(source, target, weight = 1) {
    return {source, target, weight};
}

function clique(start, size, weight = 1) {
    const edges = [];
    for (let left = start; left < start + size; left++) {
        for (let right = left + 1; right < start + size; right++) {
            edges.push(edge(left, right, weight));
        }
    }
    return edges;
}

function run(count, edges, options = {}) {
    const graph = Leiden.buildGraph(count, edges);
    const result = Leiden.runLeiden(graph, {
        resolution: 1,
        iterations: -1,
        seed: 42,
        randomness: 0.01,
        ...options
    });
    Leiden.assertPartitionIsValid(result.partition, count);
    Leiden.assertCommunitiesConnected(graph, result.partition);
    Leiden.assertNoPositiveSingleNodeMove(graph, result.partition, options.resolution ?? 1);
    return {graph, result};
}

function movedPartition(partition, node, target) {
    const result = [...partition];
    result[node] = target === -1 ? Math.max(...partition) + 1 : target;
    return Leiden.compactPartition(result);
}

test('fast move delta equals a full generalized-modularity recalculation', () => {
    const graph = Leiden.buildGraph(6, [
        edge(0, 1, 3), edge(0, 1, 2), edge(1, 2, 1.5), edge(2, 2, 0.7),
        edge(2, 3, 0.4), edge(3, 4, 2.2), edge(4, 5, 1.1), edge(3, 5, 0.8)
    ]);
    const partition = [0, 0, 0, 1, 1, 2];
    for (const resolution of [0.5, 1, 1.7, 2]) {
        const before = Leiden.quality(graph, partition, resolution);
        const communities = [...new Set(partition)];
        for (let node = 0; node < graph.count; node++) {
            for (const target of [...communities, -1]) {
                if (target === partition[node]) continue;
                const calculated = Leiden.moveDelta(
                    graph,
                    partition,
                    node,
                    target,
                    resolution
                );
                const after = Leiden.quality(
                    graph,
                    movedPartition(partition, node, target),
                    resolution
                );
                assert.ok(Math.abs(calculated - (after - before)) < EPSILON,
                    `delta mismatch for node ${node}, target ${target}, gamma ${resolution}`);
            }
        }
    }
});

test('two dense groups joined by a weak bridge remain separate', () => {
    const edges = [
        ...clique(0, 4, 3),
        ...clique(4, 4, 3),
        edge(3, 4, 0.05)
    ];
    const {result} = run(8, edges);
    assert.equal(result.communities, 2);
    assert.equal(result.partition[0], result.partition[3]);
    assert.equal(result.partition[4], result.partition[7]);
    assert.notEqual(result.partition[0], result.partition[4]);
});

test('ring, chain, and star converge to valid connected communities', () => {
    const ring = Array.from({length: 10}, (_, node) => edge(node, (node + 1) % 10));
    const chain = Array.from({length: 9}, (_, node) => edge(node, node + 1));
    const star = Array.from({length: 9}, (_, node) => edge(0, node + 1));
    for (const [name, edges] of [['ring', ring], ['chain', chain], ['star', star]]) {
        const {result} = run(10, edges);
        assert.ok(result.communities >= 1 && result.communities <= 10, name);
        assert.equal(result.converged, true, name);
    }
});

test('a complete graph becomes one community at gamma 1', () => {
    const {result} = run(7, clique(0, 7));
    assert.equal(result.communities, 1);
});

test('an edgeless graph and isolated vertices remain singletons', () => {
    const empty = run(5, []);
    assert.equal(empty.result.communities, 5);
    assert.equal(empty.result.quality, 0);

    const mixed = run(6, [edge(0, 1, 2), edge(1, 2, 2)]);
    assert.notEqual(mixed.result.partition[3], mixed.result.partition[4]);
    assert.notEqual(mixed.result.partition[4], mixed.result.partition[5]);
});

test('disconnected components are never merged into one community', () => {
    const {result} = run(9, [
        ...clique(0, 3, 2),
        ...clique(3, 4, 2),
        edge(7, 8, 1)
    ]);
    const componentByNode = [0, 0, 0, 1, 1, 1, 1, 2, 2];
    const communityComponent = new Map();
    result.partition.forEach((community, node) => {
        if (!communityComponent.has(community)) {
            communityComponent.set(community, componentByNode[node]);
        }
        assert.equal(communityComponent.get(community), componentByNode[node]);
    });
});

test('duplicate edges and self-loops are merged and preserved', () => {
    const graph = Leiden.buildGraph(3, [
        edge(0, 1, 2), edge(1, 0, 3), edge(1, 1, 4), edge(1, 1, 1)
    ]);
    assert.equal(graph.edges.length, 2);
    assert.equal(graph.totalWeight, 10);
    assert.equal(graph.selfLoop[1], 5);
    assert.equal(graph.degree[1], 15);
});

test('fast local move requeues affected neighbors', () => {
    const graph = Leiden.buildGraph(4, [edge(0, 1, 1), edge(0, 2, 2)]);
    const moved = Leiden.fastLocalMove(
        graph,
        Array.from({length: 4}, (_, node) => node),
        {resolution: 1, seed: 42}
    );
    assert.ok(moved.visits > graph.count);
    assert.ok(moved.moves > 0);
});
test('fast local move can move a vertex into a new empty community', () => {
    const graph = Leiden.buildGraph(3, [edge(0, 1, 10), edge(1, 2, 0.1)]);
    const initial = [0, 0, 0];
    assert.ok(Leiden.moveDelta(graph, initial, 2, -1, 2) > 0);
    const moved = Leiden.fastLocalMove(graph, initial, {
        resolution: 2,
        seed: 7
    });
    assert.notEqual(moved.partition[2], moved.partition[0]);
});

test('constrained refinement stays inside coarse communities and uses global quality', () => {
    const graph = Leiden.buildGraph(8, [
        ...clique(0, 4, 2), ...clique(4, 4, 2), edge(3, 4, 0.2)
    ]);
    const coarse = [0, 0, 0, 0, 1, 1, 1, 1];
    const singleton = Array.from({length: 8}, (_, node) => node);
    const before = Leiden.quality(graph, singleton, 1.3);
    const refined = Leiden.constrainedRefinement(graph, coarse, {
        resolution: 1.3,
        randomness: 0.01,
        seed: 42
    });
    const parentByRefined = new Map();
    refined.partition.forEach((community, node) => {
        if (!parentByRefined.has(community)) parentByRefined.set(community, coarse[node]);
        assert.equal(parentByRefined.get(community), coarse[node]);
    });
    assert.ok(Leiden.quality(graph, refined.partition, 1.3) + EPSILON >= before);
    Leiden.assertCommunitiesConnected(graph, refined.partition);
});

test('aggregation preserves total weight, self-loops, and parent mapping', () => {
    const graph = Leiden.buildGraph(5, [
        edge(0, 1, 2), edge(1, 2, 3), edge(2, 3, 4), edge(3, 4, 5), edge(0, 0, 1)
    ]);
    const refined = [0, 0, 1, 2, 2];
    const coarse = [0, 0, 0, 1, 1];
    const aggregate = Leiden.aggregateGraph(graph, refined, coarse);
    assert.equal(aggregate.graph.totalWeight, graph.totalWeight);
    assert.deepEqual(aggregate.initialPartition, [0, 0, 1]);
    assert.equal(aggregate.graph.selfLoop[0], 3);
    assert.equal(aggregate.graph.selfLoop[2], 5);
});

test('fixed seed is reproducible and full iterations never decrease quality', () => {
    const edges = [
        ...clique(0, 5, 2), ...clique(5, 5, 2), ...clique(10, 5, 2),
        edge(4, 5, 0.7), edge(9, 10, 0.7), edge(0, 14, 0.2)
    ];
    const first = run(15, edges, {seed: 9127, randomness: 0.01}).result;
    const second = run(15, edges, {seed: 9127, randomness: 0.01}).result;
    assert.deepEqual(first.partition, second.partition);
    assert.equal(first.quality, second.quality);
    for (let index = 1; index < first.history.length; index++) {
        assert.ok(first.history[index].quality + EPSILON
            >= first.history[index - 1].quality);
    }
});

