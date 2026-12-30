#!/usr/bin/env bash
# Compila el proyecto, levanta los nodos 4, 3 y 2 en procesos separados y
# ejecuta los escenarios del nodo 1. Los registros quedan en build/logs.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew --quiet installDist 2>/dev/null || gradle --quiet installDist

mkdir -p build/logs
pids=()
detener() { kill "${pids[@]}" 2>/dev/null || true; }
trap detener EXIT

lanzar() {
    "$1/build/install/$1/bin/$1" > "build/logs/$1.log" 2>&1 &
    pids+=($!)
}

lanzar nodo4-datos
lanzar nodo3-pasarelas
lanzar nodo2-ecommerce
sleep 3

nodo1-clientes/build/install/nodo1-clientes/bin/nodo1-clientes
