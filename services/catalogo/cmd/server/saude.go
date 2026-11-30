package main

import (
	"context"
	"fmt"
	"os"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/credentials/insecure"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
)

const prazoDoHealthCheck = 2 * time.Second

func verificarServidorLocal() error {
	cfg, err := carregarConfig(os.Getenv)
	if err != nil {
		return err
	}
	return verificarSaude(fmt.Sprintf("127.0.0.1:%d", cfg.Porta), prazoDoHealthCheck)
}

func verificarSaude(endereco string, prazo time.Duration) error {
	conexao, err := grpc.NewClient(endereco, grpc.WithTransportCredentials(insecure.NewCredentials()))
	if err != nil {
		return fmt.Errorf("conectar em %s: %w", endereco, err)
	}
	defer conexao.Close()

	ctx, cancelar := context.WithTimeout(context.Background(), prazo)
	defer cancelar()
	resp, err := healthpb.NewHealthClient(conexao).Check(ctx, &healthpb.HealthCheckRequest{})
	if err != nil {
		return fmt.Errorf("health check em %s: %w", endereco, err)
	}
	if resp.GetStatus() != healthpb.HealthCheckResponse_SERVING {
		return fmt.Errorf("health check em %s: status %s", endereco, resp.GetStatus())
	}
	return nil
}
