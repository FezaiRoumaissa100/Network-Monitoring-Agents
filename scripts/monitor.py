#!/usr/bin/env python3
"""
Script de monitoring CPU/RAM/Réseau
Utilisé par les agents JADE pour collecter les métriques système
"""

import psutil
import json
import sys
import time
from datetime import datetime

def get_system_metrics():
    """
    Collecte toutes les métriques système
    Retourne un dictionnaire JSON
    """
    metrics = {
        'timestamp': datetime.now().isoformat(),
        'cpu': {
            'percent': psutil.cpu_percent(interval=1),
            'count': psutil.cpu_count(),
            'per_cpu': psutil.cpu_percent(interval=1, percpu=True)
        },
        'memory': {
            'percent': psutil.virtual_memory().percent,
            'total_mb': psutil.virtual_memory().total / (1024 * 1024),
            'available_mb': psutil.virtual_memory().available / (1024 * 1024),
            'used_mb': psutil.virtual_memory().used / (1024 * 1024)
        },
        'network': {
            'bytes_sent': psutil.net_io_counters().bytes_sent,
            'bytes_recv': psutil.net_io_counters().bytes_recv,
            'packets_sent': psutil.net_io_counters().packets_sent,
            'packets_recv': psutil.net_io_counters().packets_recv
        }
    }
    return metrics

def get_top_processes(limit=5):
    """
    Retourne les N processus qui consomment le plus de CPU
    """
    processes = []
    for proc in psutil.process_iter(['pid', 'name', 'cpu_percent', 'memory_percent', 'username']):
        try:
            pinfo = proc.info
            if pinfo['cpu_percent'] is not None and pinfo['cpu_percent'] > 0:
                processes.append({
                    'pid': pinfo['pid'],
                    'name': pinfo['name'],
                    'cpu_percent': pinfo['cpu_percent'],
                    'memory_percent': pinfo['memory_percent'],
                    'username': pinfo['username']
                })
        except (psutil.NoSuchProcess, psutil.AccessDenied, psutil.ZombieProcess):
            pass
    
    # Trier par CPU décroissant
    processes.sort(key=lambda x: x['cpu_percent'], reverse=True)
    return processes[:limit]


def measure_bandwidth(interval=1.0):
    """
    Mesure la bande passante (tx/rx) sur une fenêtre `interval` en secondes.
    Retourne les valeurs en Mbps dans un dictionnaire.
    """
    start = psutil.net_io_counters()
    time.sleep(interval)
    end = psutil.net_io_counters()

    tx_bytes = end.bytes_sent - start.bytes_sent
    rx_bytes = end.bytes_recv - start.bytes_recv

    tx_mbps = (tx_bytes * 8) / (interval * 1_000_000)
    rx_mbps = (rx_bytes * 8) / (interval * 1_000_000)

    return {
        'tx_mbps': round(tx_mbps, 3),
        'rx_mbps': round(rx_mbps, 3),
        'total_mbps': round(tx_mbps + rx_mbps, 3)
    }

def detect_anomaly(threshold_cpu=80.0, threshold_mem=80.0):
    """
    Détecte si une anomalie existe
    Retourne True si anomalie détectée
    """
    metrics = get_system_metrics()
    
    anomaly = {
        'detected': False,
        'type': None,
        'value': None
    }
    
    if metrics['cpu']['percent'] > threshold_cpu:
        anomaly['detected'] = True
        anomaly['type'] = 'CPU'
        anomaly['value'] = metrics['cpu']['percent']
    elif metrics['memory']['percent'] > threshold_mem:
        anomaly['detected'] = True
        anomaly['type'] = 'MEMORY'
        anomaly['value'] = metrics['memory']['percent']
    
    return anomaly

def main():
    """
    Point d'entrée principal
    Accepte des arguments en ligne de commande
    """
    if len(sys.argv) > 1:
        command = sys.argv[1]
        
        if command == 'metrics':
            # Retourner toutes les métriques en JSON
            metrics = get_system_metrics()
            print(json.dumps(metrics))
        
        elif command == 'processes':
            # Retourner les top processus
            limit = int(sys.argv[2]) if len(sys.argv) > 2 else 5
            processes = get_top_processes(limit)
            print(json.dumps(processes))
        
        elif command == 'bandwidth':
            # Mesurer la bande passante sur une courte fenêtre
            interval = float(sys.argv[2]) if len(sys.argv) > 2 else 1.0
            bw = measure_bandwidth(interval)
            print(json.dumps(bw))
        
        elif command == 'detect':
            # Détecter anomalies
            threshold_cpu = float(sys.argv[2]) if len(sys.argv) > 2 else 80.0
            threshold_mem = float(sys.argv[3]) if len(sys.argv) > 3 else 80.0
            anomaly = detect_anomaly(threshold_cpu, threshold_mem)
            print(json.dumps(anomaly))
        
        elif command == 'cpu':
            # Retourner seulement le % CPU
            print(psutil.cpu_percent(interval=1))
        
        elif command == 'memory':
            # Retourner seulement le % mémoire
            print(psutil.virtual_memory().percent)
        
        else:
            print(f"Commande inconnue: {command}")
            sys.exit(1)
    else:
        # Par défaut: afficher métriques formatées
        metrics = get_system_metrics()
        print("="*50)
        print("MÉTRIQUES SYSTÈME")
        print("="*50)
        print(f"Timestamp: {metrics['timestamp']}")
        print(f"\nCPU:")
        print(f"  Utilisation: {metrics['cpu']['percent']}%")
        print(f"  Nombre de CPUs: {metrics['cpu']['count']}")
        print(f"\nMémoire:")
        print(f"  Utilisation: {metrics['memory']['percent']}%")
        print(f"  Total: {metrics['memory']['total_mb']:.2f} MB")
        print(f"  Disponible: {metrics['memory']['available_mb']:.2f} MB")
        print(f"\nTop Processus:")
        for proc in get_top_processes(3):
            print(f"  PID {proc['pid']} - {proc['name']}: {proc['cpu_percent']}% CPU")

if __name__ == '__main__':
    main()