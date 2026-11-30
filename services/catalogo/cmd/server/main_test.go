package main

import (
	"strings"
	"testing"
	"time"

	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/cache"
)

func ambiente(valores map[string]string) func(string) string {
	return func(chave string) string { return valores[chave] }
}

func TestConfigPadrao(t *testing.T) {
	cfg, err := carregarConfig(ambiente(nil))
	if err != nil {
		t.Fatalf("carregarConfig: %v", err)
	}
	if cfg.Porta != 50051 || cfg.TTL != cache.TTLPadrao || cfg.Capacidade != cache.CapacidadePadrao {
		t.Errorf("padrões errados: %+v", cfg)
	}
}

func TestConfigDoAmbiente(t *testing.T) {
	cfg, err := carregarConfig(ambiente(map[string]string{
		"CATALOGO_PORTA":      "6000",
		"CATALOGO_TTL":        "30s",
		"CATALOGO_CAPACIDADE": "50",
	}))
	if err != nil {
		t.Fatalf("carregarConfig: %v", err)
	}
	if cfg.Porta != 6000 || cfg.TTL != 30*time.Second || cfg.Capacidade != 50 {
		t.Errorf("config errada: %+v", cfg)
	}
}

func TestConfigInvalidaListaTodosOsProblemas(t *testing.T) {
	_, err := carregarConfig(ambiente(map[string]string{
		"CATALOGO_PORTA":      "99999",
		"CATALOGO_TTL":        "cinco minutos",
		"CATALOGO_CAPACIDADE": "0",
	}))
	if err == nil {
		t.Fatal("esperava erro")
	}
	for _, chave := range []string{"CATALOGO_PORTA", "CATALOGO_TTL", "CATALOGO_CAPACIDADE"} {
		if !strings.Contains(err.Error(), chave) {
			t.Errorf("erro não menciona %s: %v", chave, err)
		}
	}
}
