package grpcapi

import (
	"context"
	"log/slog"
	"strings"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/health"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
	"google.golang.org/grpc/reflection"
	"google.golang.org/grpc/status"

	catalogov1 "github.com/ctrindadedev/delivery-kmp/services/catalogo/gen/delivery/catalogo/v1"
)

func Montar(c Cache, log *slog.Logger) (*grpc.Server, *health.Server) {
	servidor := grpc.NewServer(grpc.UnaryInterceptor(InterceptorDeLog(log)))
	catalogov1.RegisterCatalogoServiceServer(servidor, NovoServidor(c, log))

	saude := health.NewServer()
	saude.SetServingStatus("", healthpb.HealthCheckResponse_SERVING)
	saude.SetServingStatus(catalogov1.CatalogoService_ServiceDesc.ServiceName, healthpb.HealthCheckResponse_SERVING)
	healthpb.RegisterHealthServer(servidor, saude)

	reflection.Register(servidor)
	return servidor, saude
}

func InterceptorDeLog(log *slog.Logger) grpc.UnaryServerInterceptor {
	return func(ctx context.Context, req any, info *grpc.UnaryServerInfo, handler grpc.UnaryHandler) (any, error) {
		inicio := time.Now()
		resp, err := handler(ctx, req)
		codigo := status.Code(err)

		nivel := slog.LevelInfo
		switch {
		case codigo == codes.Internal || codigo == codes.Unknown:
			nivel = slog.LevelError
		case strings.HasPrefix(info.FullMethod, "/grpc.health.v1."):
			nivel = slog.LevelDebug
		}
		log.LogAttrs(ctx, nivel, "rpc",
			slog.String("metodo", info.FullMethod),
			slog.String("codigo", codigo.String()),
			slog.String("duracao", time.Since(inicio).String()),
		)
		return resp, err
	}
}
