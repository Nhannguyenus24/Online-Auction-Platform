# Online Auction Platform

A comprehensive online auction platform built with microservices architecture, featuring real-time bidding, automated auctions, and integrated payment processing.

## 🚀 Features

### Core Functionalities
- **Multi-tier Category System** - Browse products across hierarchical categories
- **Real-time Bidding** - Live auction updates with WebSocket integration
- **Automated Bidding** - Set maximum bid limits and let the system bid automatically
- **Auto-extension** - Auctions automatically extend when last-minute bids are placed
- **Watch List** - Save and track favorite auction items
- **Rating System** - Bidders and sellers rate each other to build trust
- **Q&A System** - Buyers can ask sellers questions about products
- **Full-text Search** - Vietnamese-aware search with accent insensitivity

### Special Features
- **Automatic Auction System** - Users set their maximum price, and the system automatically places the minimum bid needed to stay ahead
- **Reputation-based Access Control** - Users with 80%+ positive ratings get priority bidding access
- **Smart Email Notifications** - Real-time email alerts for all important auction events
- **Post-auction Payment Flow** - Integrated payment gateway (MoMo/ZaloPay/VNPay/Stripe/PayPal) with order completion workflow
- **Real-time Chat** - WebSocket-powered chat between buyers and sellers
- **Admin Dashboard** - Comprehensive analytics and user management

## 🛠️ Technology Stack

### Backend (Microservices)
- **Framework**: Spring Boot 3.x
- **Build Tool**: Maven
- **Architecture**: Microservices with API Gateway
- **Services**:
  - Gateway Service (API Gateway & Load Balancer)
  - User Service (Authentication & User Management)
  - Products Service (Auction Listings & Bidding)
  - Chat Service (Real-time Messaging)
  - Notification Service (Email & Push Notifications)
- **Security**: JWT (Access Token + Refresh Token)
- **Database**: MySQL
- **Caching**: Redis
- **Message Queue**: RabbitMQ
- **API Documentation**: Swagger/OpenAPI
- **Monitoring**: Grafana / ELK Stack

### Frontend
- **Framework**: React 18+ with Vite
- **Router**: React Router
- **State Management**: React Context / Redux / Zustand
- **Form Handling**: Formik / React Hook Form
- **UI Architecture**: Flux pattern with unidirectional data flow
- **Styling**: Consistent design system across all pages

### DevOps
- **Containerization**: Docker & Docker Compose
- **Version Control**: Git/GitHub

## 📋 Prerequisites

- **Java**: JDK 21
- **Maven**: 3.8+
- **Node.js**: 22 with npm
- **Docker**: Latest version
- **Docker Compose**: Latest version
- **MySQL**: 8.0+ (or use Docker)
- **Redis**: Latest (or use Docker)
- **RabbitMQ**: Latest (or use Docker)

## ⚙️ Configuration & Setup

### 1. Clone the Repository
```bash
git clone https://github.com/Nhannguyenus24/Online-Auction-Platform.git
cd Online-Auction-Platform
```

### 2. Database Setup

`docker compose up -d` creates an empty `mydb` database. The products service
creates and upgrades the tables when it starts, so start it first. The sample
data is optional and **deletes existing rows**:

```bash
docker exec -i mysql mysql -uroot -proot123 mydb < docs/sample_data.sql
```

### 3. Backend Configuration

The services read their settings from environment variables, with defaults that
match `docker-compose.yml`. See [backend/.env.example](backend/.env.example) and
the [configuration reference](docs/SYSTEM.md#7-cấu-hình).

### 4. Frontend Configuration

Create `.env` file in the `frontend/` directory:

```env
VITE_API_URL=http://localhost:8080
VITE_CHAT_API_URL=http://localhost:8085
VITE_CHAT_WS_URL=http://localhost:8085/ws-chat
VITE_GOOGLE_CLIENT_ID=your-google-client-id
VITE_RECAPTCHA_SITE_KEY=your-recaptcha-site-key-here
VITE_STRIPE_PUBLISHABLE_KEY=your-stripe-publishable-key
```

**Note:** To get a reCAPTCHA v2 site key:
1. Go to https://www.google.com/recaptcha/admin/create
2. Register a new site with reCAPTCHA v2 "I'm not a robot" Checkbox
3. Add your domain (localhost for development)
4. Copy the Site Key and add it to your `.env` file

## 🚀 Running the Application

```bash
export JWT_SECRET=$(openssl rand -hex 32)         # required; same value for gateway, user and chat
export GRPC_INTERNAL_TOKEN=$(openssl rand -hex 32) # required; same value for gateway, user and products
docker compose up -d                              # MySQL, Redis, RabbitMQ, Loki, Grafana
cd backend && mvn clean install -DskipTests       # then start each service
cd frontend && npm ci --legacy-peer-deps && npm run dev
```

The complete steps are in [docs/SYSTEM.md](docs/SYSTEM.md#8-chạy-ở-local).

## 📖 Documentation

- [System documentation](docs/SYSTEM.md): architecture, flows, data, configuration, operations (Vietnamese)
- [Improvement plan](docs/IMPROVEMENT_PLAN.md): known issues and roadmap (Vietnamese)
- [Deployment](backend/DEPLOYMENT.md): run a release on a server
- [CI and releases](.github/CI.md)
- [Contributing](CONTRIBUTING.md) and [security policy](SECURITY.md)

## 📚 API Documentation

Once the backend services are running, access the Swagger documentation at:
- Gateway: http://localhost:8080/swagger-ui.html

## 👥 User Roles

1. **Guest** - Browse auctions, search products, view details
2. **Bidder** - Place bids, manage watch list, ask questions
3. **Seller** - List products, manage auctions, answer questions
4. **Administrator** - Manage categories, users, and system settings

## 📝 Sample Data

The database comes pre-loaded with:
- 20+ auction products across 4-5 categories
- Sample users (bidders, sellers, admin)
- Bid history for each product (minimum 5 bids)
- Product descriptions and images

## 🔐 Security Features

- Password encryption using bcrypt/scrypt
- JWT-based authentication with refresh tokens
- OTP verification for email confirmation
- reCAPTCHA for registration
- Role-based access control (RBAC)

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

## 👨‍💻 Development Team

HCMUS 22KTPM2 - Final Project

---

For detailed feature specifications in Vietnamese, please refer to the project documentation.
