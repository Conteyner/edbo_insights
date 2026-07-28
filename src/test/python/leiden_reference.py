import json
import sys

import igraph as ig
import leidenalg as la


def main() -> None:
    request = json.load(sys.stdin)
    edges = request.get("edges", [])
    graph = ig.Graph(
        n=int(request["count"]),
        edges=[(int(edge["source"]), int(edge["target"])) for edge in edges],
        directed=False,
    )
    weights = [float(edge["weight"]) for edge in edges]
    graph.es["weight"] = weights
    resolution = float(request.get("resolution", 1.0))
    partition = la.find_partition(
        graph,
        la.RBConfigurationVertexPartition,
        weights="weight",
        resolution_parameter=resolution,
        n_iterations=-1,
        seed=int(request.get("seed", 42)),
    )
    total_weight = sum(weights)
    normalized_quality = (
        partition.quality() / (2.0 * total_weight)
        if total_weight > 0
        else 0.0
    )
    json.dump(
        {
            "membership": partition.membership,
            "communities": len(set(partition.membership)),
            "quality": normalized_quality,
        },
        sys.stdout,
    )


if __name__ == "__main__":
    main()
