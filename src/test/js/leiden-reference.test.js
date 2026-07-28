const test = require('node:test');
const assert = require('node:assert/strict');
const {spawnSync} = require('node:child_process');
const path = require('node:path');
const Leiden = require('../../js/leiden.js');

const referencePython = process.env.LEIDEN_REFERENCE_PYTHON;
const referenceScript = process.env.LEIDEN_REFERENCE_SCRIPT
    || path.join(__dirname, '..', 'python', 'leiden_reference.py');

function edge(source, target, weight = 1) {
    return {source, target, weight};
}

function clique(start, size, weight = 1) {
    const result = [];
    for (let left = start; left < start + size; left++) {
        for (let right = left + 1; right < start + size; right++) {
            result.push(edge(left, right, weight));
        }
    }
    return result;
}

function runReference(fixture) {
    const result = spawnSync(referencePython, [referenceScript], {
        input: JSON.stringify(fixture),
        encoding: 'utf8'
    });
    assert.equal(result.status, 0, result.stderr);
    return JSON.parse(result.stdout);
}

const fixtures = [
    {
        name: 'two dense groups',
        count: 8,
        edges: [...clique(0, 4, 3), ...clique(4, 4, 3), edge(3, 4, 0.05)],
        resolution: 1,
        seed: 42
    },
    {
        name: 'ring',
        count: 12,
        edges: Array.from({length: 12}, (_, node) => edge(node, (node + 1) % 12)),
        resolution: 1,
        seed: 42
    },
    {
        name: 'three weighted groups',
        count: 15,
        edges: [
            ...clique(0, 5, 2), ...clique(5, 5, 2), ...clique(10, 5, 2),
            edge(4, 5, 0.5), edge(9, 10, 0.5), edge(0, 14, 0.2)
        ],
        resolution: 1.3,
        seed: 9127
    },
    {
        name: 'self-loop and duplicate edges',
        count: 6,
        edges: [
            edge(0, 1, 2), edge(1, 0, 3), edge(1, 1, 1.5),
            edge(2, 3, 2), edge(3, 4, 2), edge(4, 5, 2), edge(2, 5, 0.3)
        ],
        resolution: 0.8,
        seed: 7
    }
];

test('JavaScript Leiden is comparable with official leidenalg', {
    skip: !referencePython && 'Set LEIDEN_REFERENCE_PYTHON to run the official reference.'
}, () => {
    for (const fixture of fixtures) {
        const graph = Leiden.buildGraph(fixture.count, fixture.edges);
        const actual = Leiden.runLeidenBestOf(graph, {
            resolution: fixture.resolution,
            iterations: -1,
            seed: fixture.seed,
            randomness: 0.01,
            starts: 3
        });
        const reference = runReference(fixture);
        assert.ok(actual.quality + 1e-8 >= reference.quality - 1e-6,
            `${fixture.name}: JS quality ${actual.quality}, reference ${reference.quality}`);
        assert.ok(Math.abs(actual.communities - reference.communities) <= 1,
            `${fixture.name}: JS communities ${actual.communities}, reference ${reference.communities}`);
        Leiden.assertCommunitiesConnected(graph, actual.partition);
        Leiden.assertNoPositiveSingleNodeMove(
            graph,
            actual.partition,
            fixture.resolution
        );
    }
});



