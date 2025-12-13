#!/usr/bin/env python3
"""
Script de charge CPU intensive - Simule calcul distribué/minage
Utilise multiprocessing pour charger VRAIMENT le CPU
"""
import multiprocessing
import hashlib
import time
import sys

def crypto_hash_worker(worker_id, duration, difficulty=6):
    """
    Worker qui simule du minage en calculant des hash SHA256
    Similaire à ce que fait un vrai mineur de crypto
    """
    print(f"[Worker {worker_id}] Demarrage mining simulation...")
    end_time = time.time() + duration
    counter = 0
    target = "0" * difficulty  # Difficulté: trouver hash commençant par X zéros
    
    while time.time() < end_time:
        # Simule la recherche de nonce (comme le mining Bitcoin)
        nonce = 0
        while nonce < 1000000:  # 1 million d'essais par cycle
            data = f"block_{worker_id}_{counter}_{nonce}".encode()
            hash_result = hashlib.sha256(data).hexdigest()
            
            # Vérifie si on a trouvé un hash valide
            if hash_result.startswith(target):
                print(f"[Worker {worker_id}] Block found! Nonce: {nonce}")
            
            nonce += 1
        
        counter += 1
    
    print(f"[Worker {worker_id}] Termine - {counter} iterations")

def matrix_multiply_worker(worker_id, duration):
    """
    Worker qui fait des multiplications matricielles intensives
    """
    print(f"[Worker {worker_id}] Demarrage matrix operations...")
    end_time = time.time() + duration
    
    while time.time() < end_time:
        # Créer deux matrices 500x500 et les multiplier
        matrix_a = [[i * j for j in range(500)] for i in range(500)]
        matrix_b = [[i + j for j in range(500)] for i in range(500)]
        
        # Multiplication matricielle (très gourmande en CPU)
        result = [[sum(a * b for a, b in zip(row_a, col_b)) 
                   for col_b in zip(*matrix_b)] 
                  for row_a in matrix_a]
    
    print(f"[Worker {worker_id}] Termine")

def prime_finder_worker(worker_id, duration):
    """
    Worker qui cherche des nombres premiers
    """
    print(f"[Worker {worker_id}] Demarrage prime search...")
    end_time = time.time() + duration
    start_num = worker_id * 1000000
    
    def is_prime(n):
        if n < 2:
            return False
        for i in range(2, int(n**0.5) + 1):
            if n % i == 0:
                return False
        return True
    
    primes_found = 0
    num = start_num
    
    while time.time() < end_time:
        if is_prime(num):
            primes_found += 1
        num += 1
    
    print(f"[Worker {worker_id}] Termine - {primes_found} primes found")

def burn_cpu(num_cores=1, duration=60, mode='crypto'):
    """
    Lance plusieurs workers pour charger le CPU
    
    Args:
        num_cores: Nombre de cœurs à utiliser
        duration: Durée en secondes
        mode: 'crypto' (mining sim), 'matrix', 'prime'
    """
    print("="*60)
    print("CHARGE CPU INTENSIVE")
    print("="*60)
    print(f"Mode: {mode}")
    print(f"Cores: {num_cores}")
    print(f"Duree: {duration}s")
    print("="*60)
    
    # Choisir le type de worker
    if mode == 'crypto':
        worker_func = crypto_hash_worker
    elif mode == 'matrix':
        worker_func = matrix_multiply_worker
    elif mode == 'prime':
        worker_func = prime_finder_worker
    else:
        worker_func = crypto_hash_worker
    
    processes = []
    for i in range(num_cores):
        if mode == 'crypto':
            p = multiprocessing.Process(target=worker_func, args=(i, duration, 6))
        else:
            p = multiprocessing.Process(target=worker_func, args=(i, duration))
        p.start()
        processes.append(p)
    
    # Attendre que tous se terminent
    for p in processes:
        p.join()
    
    print("="*60)
    print("TERMINE")
    print("="*60)

if __name__ == '__main__':
    # Arguments: cores duration mode
    cores = int(sys.argv[1]) if len(sys.argv) > 1 else 1
    duration = int(sys.argv[2]) if len(sys.argv) > 2 else 60
    mode = sys.argv[3] if len(sys.argv) > 3 else 'crypto'
    
    burn_cpu(cores, duration, mode)