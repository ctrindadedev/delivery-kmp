package main

import (
	"io"
	"log/slog"
	"net"
	"testing"
	"time"

	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/cache"
	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/grpcapi"
)

func TestVerificarSaudeComServidorNoAr(t *testing.T) {
	c, err := cache.Novo(cache.Config{})
	if err != nil {
		t.Fatalf("cache.Novo: %v", err)
	}
	ouvinte, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("Listen: %v", err)
	}
	servidor, saude := grpcapi.Montar(c, slog.New(slog.NewTextHandler(io.Discard, nil)))
	go func() { _ = servidor.Serve(ouvinte) }()
	t.Cleanup(servidor.Stop)

	if err := verificarSaude(ouvinte.Addr().String(), time.Second); err != nil {
		t.Fatalf("esperava SERVING: %v", err)
	}

	saude.Shutdown()
	if err := verificarSaude(ouvinte.Addr().String(), time.Second); err == nil {
		t.Fatal("esperava erro com o servidor em NOT_SERVING")
	}
}

func TestVerificarSaudeSemServidor(t *testing.T) {
	ouvinte, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("Listen: %v", err)
	}
	endereco := ouvinte.Addr().String()
	_ = ouvinte.Close()

	if err := verificarSaude(endereco, 500*time.Millisecond); err == nil {
		t.Fatal("esperava erro sem ninguém escutando")
	}
}
