package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"strconv"
	"syscall"
	"time"

	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/cache"
	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/grpcapi"
)

const (
	portaPadrao         = 50051
	prazoDeEncerramento = 10 * time.Second
)

type config struct {
	Porta      int
	TTL        time.Duration
	Capacidade int
}

func main() {
	verificar := flag.Bool("healthcheck", false, "consulta o health check do servidor local e sai com 0 se estiver SERVING")
	flag.Parse()
	if *verificar {
		if err := verificarServidorLocal(); err != nil {
			fmt.Fprintln(os.Stderr, err)
			os.Exit(1)
		}
		return
	}

	log := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	if err := executar(log); err != nil {
		log.Error("catalogo encerrou com erro", slog.Any("erro", err))
		os.Exit(1)
	}
}

func executar(log *slog.Logger) error {
	cfg, err := carregarConfig(os.Getenv)
	if err != nil {
		return err
	}

	c, err := cache.Novo(cache.Config{TTL: cfg.TTL, Capacidade: cfg.Capacidade})
	if err != nil {
		return err
	}

	ouvinte, err := net.Listen("tcp", fmt.Sprintf(":%d", cfg.Porta))
	if err != nil {
		return fmt.Errorf("abrir porta %d: %w", cfg.Porta, err)
	}

	servidor, saude := grpcapi.Montar(c, log)

	ctx, parar := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer parar()

	erros := make(chan error, 1)
	go func() { erros <- servidor.Serve(ouvinte) }()
	log.Info("catalogo no ar",
		slog.Int("porta", cfg.Porta),
		slog.String("ttl", cfg.TTL.String()),
		slog.Int("capacidade", cfg.Capacidade),
	)

	select {
	case err := <-erros:
		return fmt.Errorf("servidor gRPC: %w", err)
	case <-ctx.Done():
	}

	log.Info("sinal recebido, encerrando")
	saude.Shutdown()

	encerrado := make(chan struct{})
	go func() {
		servidor.GracefulStop()
		close(encerrado)
	}()
	select {
	case <-encerrado:
	case <-time.After(prazoDeEncerramento):
		log.Warn("encerramento gracioso excedeu o prazo, forçando", slog.String("prazo", prazoDeEncerramento.String()))
		servidor.Stop()
	}
	log.Info("catalogo encerrado")
	return nil
}

func carregarConfig(getenv func(string) string) (config, error) {
	cfg := config{Porta: portaPadrao, TTL: cache.TTLPadrao, Capacidade: cache.CapacidadePadrao}
	var erros []error

	if v := getenv("CATALOGO_PORTA"); v != "" {
		porta, err := strconv.Atoi(v)
		if err != nil || porta < 1 || porta > 65535 {
			erros = append(erros, fmt.Errorf("CATALOGO_PORTA=%q: precisa ser um número entre 1 e 65535", v))
		} else {
			cfg.Porta = porta
		}
	}
	if v := getenv("CATALOGO_TTL"); v != "" {
		ttl, err := time.ParseDuration(v)
		if err != nil || ttl <= 0 {
			erros = append(erros, fmt.Errorf("CATALOGO_TTL=%q: precisa ser uma duração positiva, como 5m ou 30s", v))
		} else {
			cfg.TTL = ttl
		}
	}
	if v := getenv("CATALOGO_CAPACIDADE"); v != "" {
		capacidade, err := strconv.Atoi(v)
		if err != nil || capacidade <= 0 {
			erros = append(erros, fmt.Errorf("CATALOGO_CAPACIDADE=%q: precisa ser um inteiro positivo", v))
		} else {
			cfg.Capacidade = capacidade
		}
	}
	return cfg, errors.Join(erros...)
}
