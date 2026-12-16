# syntax=docker/dockerfile:1.7
# continoid-rendezvous, the Connect anywhere control service (docs/connect-anywhere.md, section 6).
# The Rust build runs natively and cross-compiles to a static
# musl binary with cargo-zigbuild, so nothing is emulated. Context: the repository root.
FROM --platform=$BUILDPLATFORM ghcr.io/rust-cross/cargo-zigbuild:0.20.1 AS build
ARG TARGETARCH
WORKDIR /src
COPY rust/ rust/
COPY LICENSE /out/Continoid-LICENSE.txt
COPY server/rendezvous/continoid-rendezvous.toml server/rendezvous/continoid-rendezvous.toml
RUN case "$TARGETARCH" in \
      arm64) target=aarch64-unknown-linux-musl ;; \
      amd64) target=x86_64-unknown-linux-musl ;; \
      *) echo "unsupported architecture $TARGETARCH" >&2; exit 1 ;; \
    esac \
 && rustup target add "$target" \
 && cd rust \
 && cargo zigbuild --release --locked -p continoid-rendezvous --target "$target" \
 && install -D "target/$target/release/continoid-rendezvous" /out/continoid-rendezvous

FROM scratch
COPY --from=build /out/continoid-rendezvous /continoid-rendezvous
COPY --from=build /out/Continoid-LICENSE.txt /Continoid-LICENSE.txt
COPY server/rendezvous/continoid-rendezvous.toml /etc/continoid/continoid-rendezvous.toml
USER 65534:65534
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --start-interval=5s CMD ["/continoid-rendezvous", "--health"]
ENTRYPOINT ["/continoid-rendezvous"]
CMD ["/etc/continoid/continoid-rendezvous.toml"]
