package grpcapi_test

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"net"
	"strings"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/credentials/insecure"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
	"google.golang.org/grpc/status"
	"google.golang.org/grpc/test/bufconn"

	catalogov1 "github.com/ctrindadedev/delivery-kmp/services/catalogo/gen/delivery/catalogo/v1"
	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/cache"
	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/grpcapi"
)

const restauranteID = "7f1c2a9e-3b4d-4e5f-8a6b-1c2d3e4f5a6b"

var logMudo = slog.New(slog.NewTextHandler(io.Discard, nil))

func conectar(t *testing.T, c grpcapi.Cache) *grpc.ClientConn {
	t.Helper()
	ouvinte := bufconn.Listen(1 << 20)
	servidor, _ := grpcapi.Montar(c, logMudo)
	go func() { _ = servidor.Serve(ouvinte) }()
	t.Cleanup(servidor.Stop)

	conexao, err := grpc.NewClient("passthrough:///bufnet",
		grpc.WithContextDialer(func(ctx context.Context, _ string) (net.Conn, error) { return ouvinte.DialContext(ctx) }),
		grpc.WithTransportCredentials(insecure.NewCredentials()),
	)
	if err != nil {
		t.Fatalf("NewClient: %v", err)
	}
	t.Cleanup(func() { _ = conexao.Close() })
	return conexao
}

func cacheReal(t *testing.T) *cache.Cache {
	t.Helper()
	c, err := cache.Novo(cache.Config{})
	if err != nil {
		t.Fatalf("cache.Novo: %v", err)
	}
	return c
}

func exigirCodigo(t *testing.T, err error, esperado codes.Code) {
	t.Helper()
	if got := status.Code(err); got != esperado {
		t.Fatalf("código = %s, esperado %s (erro: %v)", got, esperado, err)
	}
}

func TestCicloGuardarObterInvalidar(t *testing.T) {
	cliente := catalogov1.NewCatalogoServiceClient(conectar(t, cacheReal(t)))
	ctx := context.Background()

	itens := []*catalogov1.ItemDoCardapio{
		{Id: "i1", Nome: "Pizza", Descricao: "Mussarela", PrecoCentavos: 4590, Disponivel: true},
		{Id: "i2", Nome: "Refrigerante", PrecoCentavos: 800},
	}
	if _, err := cliente.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{RestauranteId: restauranteID, Itens: itens}); err != nil {
		t.Fatalf("GuardarCardapio: %v", err)
	}

	resp, err := cliente.ObterCardapio(ctx, &catalogov1.ObterCardapioRequest{RestauranteId: restauranteID})
	if err != nil {
		t.Fatalf("ObterCardapio: %v", err)
	}
	cardapio := resp.GetCardapio()
	if cardapio.GetRestauranteId() != restauranteID {
		t.Errorf("restaurante_id = %q", cardapio.GetRestauranteId())
	}
	if len(cardapio.GetItens()) != 2 {
		t.Fatalf("itens = %d, esperado 2", len(cardapio.GetItens()))
	}
	primeiro := cardapio.GetItens()[0]
	if primeiro.GetId() != "i1" || primeiro.GetNome() != "Pizza" || primeiro.GetDescricao() != "Mussarela" ||
		primeiro.GetPrecoCentavos() != 4590 || !primeiro.GetDisponivel() {
		t.Errorf("primeiro item convertido errado: %v", primeiro)
	}
	if cardapio.GetItens()[1].GetDisponivel() {
		t.Errorf("segundo item deveria estar indisponível")
	}
	if cardapio.GetGuardadoEm().AsTime().IsZero() {
		t.Errorf("guardado_em vazio")
	}

	inv, err := cliente.InvalidarCardapio(ctx, &catalogov1.InvalidarCardapioRequest{RestauranteId: restauranteID})
	if err != nil {
		t.Fatalf("InvalidarCardapio: %v", err)
	}
	if !inv.GetRemovido() {
		t.Errorf("removido = false, esperado true")
	}

	_, err = cliente.ObterCardapio(ctx, &catalogov1.ObterCardapioRequest{RestauranteId: restauranteID})
	exigirCodigo(t, err, codes.NotFound)

	inv, err = cliente.InvalidarCardapio(ctx, &catalogov1.InvalidarCardapioRequest{RestauranteId: restauranteID})
	if err != nil {
		t.Fatalf("InvalidarCardapio repetido: %v", err)
	}
	if inv.GetRemovido() {
		t.Errorf("removido = true na segunda invalidação")
	}
}

func TestGuardarCardapioVazioEhValido(t *testing.T) {
	cliente := catalogov1.NewCatalogoServiceClient(conectar(t, cacheReal(t)))
	ctx := context.Background()

	if _, err := cliente.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{RestauranteId: restauranteID}); err != nil {
		t.Fatalf("GuardarCardapio: %v", err)
	}
	resp, err := cliente.ObterCardapio(ctx, &catalogov1.ObterCardapioRequest{RestauranteId: restauranteID})
	if err != nil {
		t.Fatalf("ObterCardapio: %v", err)
	}
	if n := len(resp.GetCardapio().GetItens()); n != 0 {
		t.Errorf("itens = %d, esperado 0", n)
	}
}

func TestArgumentoInvalido(t *testing.T) {
	cliente := catalogov1.NewCatalogoServiceClient(conectar(t, cacheReal(t)))
	ctx := context.Background()

	casos := map[string]func() error{
		"obter com id vazio": func() error {
			_, err := cliente.ObterCardapio(ctx, &catalogov1.ObterCardapioRequest{RestauranteId: "  "})
			return err
		},
		"guardar com id vazio": func() error {
			_, err := cliente.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{})
			return err
		},
		"invalidar com id vazio": func() error {
			_, err := cliente.InvalidarCardapio(ctx, &catalogov1.InvalidarCardapioRequest{})
			return err
		},
		"item sem id": func() error {
			_, err := cliente.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{
				RestauranteId: restauranteID,
				Itens:         []*catalogov1.ItemDoCardapio{{Nome: "Sem id", PrecoCentavos: 100}},
			})
			return err
		},
		"preço negativo": func() error {
			_, err := cliente.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{
				RestauranteId: restauranteID,
				Itens:         []*catalogov1.ItemDoCardapio{{Id: "i1", PrecoCentavos: -1}},
			})
			return err
		},
	}
	for nome, chamar := range casos {
		t.Run(nome, func(t *testing.T) { exigirCodigo(t, chamar(), codes.InvalidArgument) })
	}
}

func TestDeadlineVencido(t *testing.T) {
	cliente := catalogov1.NewCatalogoServiceClient(conectar(t, cacheReal(t)))
	ctx, cancelar := context.WithDeadline(context.Background(), time.Now().Add(-time.Second))
	defer cancelar()

	_, err := cliente.ObterCardapio(ctx, &catalogov1.ObterCardapioRequest{RestauranteId: restauranteID})
	exigirCodigo(t, err, codes.DeadlineExceeded)
}

func TestHealthCheckServing(t *testing.T) {
	saude := healthpb.NewHealthClient(conectar(t, cacheReal(t)))

	for _, servico := range []string{"", catalogov1.CatalogoService_ServiceDesc.ServiceName} {
		resp, err := saude.Check(context.Background(), &healthpb.HealthCheckRequest{Service: servico})
		if err != nil {
			t.Fatalf("Check(%q): %v", servico, err)
		}
		if resp.GetStatus() != healthpb.HealthCheckResponse_SERVING {
			t.Errorf("Check(%q) = %s, esperado SERVING", servico, resp.GetStatus())
		}
	}
}

type cacheQueFalha struct{ erro error }

func (c cacheQueFalha) Obter(context.Context, string) (cache.Cardapio, error) {
	return cache.Cardapio{}, c.erro
}

func (c cacheQueFalha) Guardar(context.Context, string, []cache.Item) (cache.Cardapio, error) {
	return cache.Cardapio{}, c.erro
}

func (c cacheQueFalha) Invalidar(context.Context, string) (bool, error) {
	return false, c.erro
}

func TestTraducaoDeErros(t *testing.T) {
	casos := []struct {
		nome     string
		erro     error
		esperado codes.Code
	}{
		{"id inválido embrulhado", errors.Join(errors.New("contexto"), cache.ErrIDInvalido), codes.InvalidArgument},
		{"item inválido", cache.ErrItemInvalido, codes.InvalidArgument},
		{"não encontrado", cache.ErrNaoEncontrado, codes.NotFound},
		{"deadline", context.DeadlineExceeded, codes.DeadlineExceeded},
		{"cancelado", context.Canceled, codes.Canceled},
		{"outro erro", errors.New("segredo: mutex corrompido em 0xdeadbeef"), codes.Internal},
	}
	for _, caso := range casos {
		t.Run(caso.nome, func(t *testing.T) {
			servidor := grpcapi.NovoServidor(cacheQueFalha{erro: caso.erro}, logMudo)
			_, err := servidor.ObterCardapio(context.Background(), &catalogov1.ObterCardapioRequest{RestauranteId: restauranteID})
			exigirCodigo(t, err, caso.esperado)
		})
	}
}

func TestErroInternoNaoVazaDetalhes(t *testing.T) {
	cliente := catalogov1.NewCatalogoServiceClient(conectar(t, cacheQueFalha{erro: errors.New("segredo: mutex corrompido")}))

	_, err := cliente.InvalidarCardapio(context.Background(), &catalogov1.InvalidarCardapioRequest{RestauranteId: restauranteID})
	exigirCodigo(t, err, codes.Internal)
	if msg := status.Convert(err).Message(); strings.Contains(msg, "segredo") {
		t.Errorf("mensagem vazou o erro interno: %q", msg)
	}
}

func TestCanceladoDuranteAChamada(t *testing.T) {
	servidor := grpcapi.NovoServidor(cacheReal(t), logMudo)
	ctx, cancelar := context.WithCancel(context.Background())
	cancelar()

	_, err := servidor.GuardarCardapio(ctx, &catalogov1.GuardarCardapioRequest{RestauranteId: restauranteID})
	exigirCodigo(t, err, codes.Canceled)
}
